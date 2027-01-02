// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.management.ThreadMXBean;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.event.EventBus;
import dev.brms.eris.plugin.event.EventInvoker;
import dev.brms.eris.plugin.event.ListenerInvokers;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventBusTest {

    static final class Cancellable {
        boolean cancelled;
    }

    static final class Listener {
        final List<String> log = new ArrayList<>();

        public void onEvent(String event) {
            log.add(event);
        }

        static final List<String> staticLog = new ArrayList<>();

        public static void onStatic(String event) {
            staticLog.add(event);
        }

        @SuppressWarnings("unused")
        private void onPrivate(Cancellable event) {
            log.add("private");
        }
    }

    private final EventBus bus = new EventBus(e -> e instanceof Cancellable c && c.cancelled);
    private final FailureBoundary boundary =
            FailureBoundary.withDefaults("P", System.getLogger("test"), b -> {});

    @Test
    void dispatchesInPriorityOrderStable() {
        List<String> order = new ArrayList<>();
        bus.register(String.class, "o", 2, false, boundary, e -> order.add("high-1"));
        bus.register(String.class, "o", 0, false, boundary, e -> order.add("low"));
        bus.register(String.class, "o", 2, false, boundary, e -> order.add("high-2"));
        bus.register(String.class, "o", 1, false, boundary, e -> order.add("mid"));

        bus.post("x");

        assertThat(order).containsExactly("low", "mid", "high-1", "high-2");
    }

    @Test
    void ignoreCancelledSkipsHandlers() {
        List<String> seen = new ArrayList<>();
        bus.register(Cancellable.class, "o", 0, true, boundary, e -> seen.add("skipped"));
        bus.register(Cancellable.class, "o", 0, false, boundary, e -> seen.add("ran"));
        Cancellable event = new Cancellable();
        event.cancelled = true;

        bus.post(event);

        assertThat(seen).containsExactly("ran");
    }

    @Test
    void failingHandlerDoesNotStopOthers() {
        List<String> seen = new ArrayList<>();
        bus.register(
                String.class,
                "o",
                0,
                false,
                boundary,
                e -> {
                    throw new IllegalStateException("boom");
                });
        bus.register(String.class, "o", 1, false, boundary, e -> seen.add("after"));

        bus.post("x");

        assertThat(seen).containsExactly("after");
        assertThat(boundary.stats().failures()).isEqualTo(1);
    }

    @Test
    void unregisterAllRemovesOnlyThatOwner() {
        List<String> seen = new ArrayList<>();
        bus.register(String.class, "a", 0, false, boundary, e -> seen.add("a"));
        bus.register(String.class, "b", 0, false, boundary, e -> seen.add("b"));

        bus.unregisterAll("a");
        bus.post("x");

        assertThat(seen).containsExactly("b");
        assertThat(bus.hasListeners(String.class)).isTrue();
        bus.unregisterAll("b");
        assertThat(bus.hasListeners(String.class)).isFalse();
    }

    @Test
    void invokersCallPublicAndPrivateMethods() throws Throwable {
        Listener listener = new Listener();
        Method pub = Listener.class.getMethod("onEvent", String.class);
        Method priv = Listener.class.getDeclaredMethod("onPrivate", Cancellable.class);

        EventInvoker a = ListenerInvokers.create(listener, pub);
        EventInvoker b = ListenerInvokers.create(listener, priv);
        a.invoke("hello");
        b.invoke(new Cancellable());

        assertThat(listener.log).containsExactly("hello", "private");
        assertThat(a.getClass().isHidden()).as("a class of its own").isTrue();
    }

    @Test
    void aListenerWhoseLoaderDoesNotSeeErisIsStillCalledDirectly() throws Throwable {
        String name = IsolatedHandler.class.getName();
        ClassLoader plugin = isolated();
        Class<?> type = plugin.loadClass(name);
        Object listener = type.getConstructor().newInstance();
        EventInvoker invoker =
                ListenerInvokers.create(listener, type.getMethod("on", StringBuilder.class));
        StringBuilder frames = new StringBuilder();

        invoker.invoke(frames);

        // Its own caller is the generated invoker, which stack traces leave out: no helper of the
        // invokers stands between.
        assertThat(frames.toString())
                .startsWith("on\naListenerWhoseLoaderDoesNotSeeErisIsStillCalledDirectly");
    }

    @Test
    void anInvokerDoesNotKeepAPluginsLoaderAliveOnceDropped() throws Throwable {
        var loader = invokeInADroppedLoader();
        for (int i = 0; i < 100 && loader.get() != null; i++) {
            System.gc();
            Thread.sleep(20);
        }

        assertThat(loader.get()).as("the plugin's class loader").isNull();
    }

    /** In a method of its own, so that no local keeps anything of the loader. */
    private static java.lang.ref.WeakReference<ClassLoader> invokeInADroppedLoader()
            throws Throwable {
        ClassLoader plugin = isolated();
        Class<?> type = plugin.loadClass(IsolatedHandler.class.getName());
        ListenerInvokers.create(
                        type.getConstructor().newInstance(),
                        type.getMethod("on", StringBuilder.class))
                .invoke(new StringBuilder());
        return new java.lang.ref.WeakReference<>(plugin);
    }

    /** A loader that defines {@link IsolatedHandler} itself and sees nothing else of Eris. */
    private static ClassLoader isolated() throws java.io.IOException {
        String name = IsolatedHandler.class.getName();
        byte[] bytes;
        try (var in = IsolatedHandler.class.getResourceAsStream("IsolatedHandler.class")) {
            bytes = in.readAllBytes();
        }
        return new ClassLoader(ClassLoader.getPlatformClassLoader()) {
            @Override
            protected Class<?> findClass(String wanted) throws ClassNotFoundException {
                if (!wanted.equals(name)) {
                    throw new ClassNotFoundException(wanted);
                }
                return defineClass(wanted, bytes, 0, bytes.length);
            }
        };
    }

    @Test
    void whatAHandlerThrowsComesOutUnchanged() throws Throwable {
        Method handler = Throwing.class.getDeclaredMethod("on", Throwable.class);
        EventInvoker invoker = ListenerInvokers.create(new Throwing(), handler);

        for (Throwable thrown :
                new Throwable[] {
                    new IllegalStateException("unchecked"),
                    new java.io.IOException("checked"),
                    new AssertionError("an error")
                }) {
            assertThatThrownBy(() -> invoker.invoke(thrown)).isSameAs(thrown);
        }
    }

    /** Throws the event it is given, checked or not. */
    private static final class Throwing {
        @SuppressWarnings("unused")
        private void on(Throwable event) throws Throwable {
            throw event;
        }
    }

    @Test
    void aStaticHandlerMethodIsBoundWithoutAReceiver() throws Throwable {
        Method handler = Listener.class.getMethod("onStatic", String.class);
        EventInvoker invoker = ListenerInvokers.create(new Listener(), handler);
        invoker.invoke("static");

        assertThat(Listener.staticLog).containsExactly("static");
    }

    @Test
    void dispatchWithoutListenersAllocatesNothing() {
        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        Object event = new Object();
        for (int i = 0; i < 100_000; i++) {
            bus.post(event);
        }
        long id = Thread.currentThread().threadId();
        long before = mx.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1_000_000; i++) {
            bus.post(event);
            bus.hasListeners(Object.class);
        }
        long after = mx.getThreadAllocatedBytes(id);

        assertThat(after - before).isLessThan(1_024);
    }

    @Test
    void dispatchWithListenersAllocatesNothing() {
        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long[] counter = new long[1];
        bus.register(Object.class, "o", 0, true, boundary, e -> counter[0]++);
        Object event = new Object();
        for (int i = 0; i < 100_000; i++) {
            bus.post(event);
        }
        long id = Thread.currentThread().threadId();
        long before = mx.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1_000_000; i++) {
            bus.post(event);
        }
        long after = mx.getThreadAllocatedBytes(id);

        assertThat(after - before).isLessThan(1_024);
        assertThat(counter[0]).isEqualTo(1_100_000L);
    }

    @Test
    void cancelAwareFlagFollowsRegistrationsAndUnregisterAll() {
        assertThat(bus.hasCancelAwareListeners(Cancellable.class)).isFalse();
        bus.register(Cancellable.class, "a", 0, true, boundary, e -> {});
        assertThat(bus.hasCancelAwareListeners(Cancellable.class)).isFalse();
        bus.register(Cancellable.class, "b", 0, false, boundary, e -> {});
        assertThat(bus.hasCancelAwareListeners(Cancellable.class)).isTrue();

        bus.unregisterAll("b");
        assertThat(bus.hasCancelAwareListeners(Cancellable.class)).isFalse();
        assertThat(bus.hasListeners(Cancellable.class)).isTrue();
    }

    @Test
    void postVetoedRecancelsAfterEachHandlerAndSkipsIgnoreCancelled() {
        List<String> seen = new ArrayList<>();
        bus.register(
                Cancellable.class,
                "o",
                0,
                false,
                boundary,
                e -> {
                    seen.add("a:" + ((Cancellable) e).cancelled);
                    ((Cancellable) e).cancelled = false;
                });
        bus.register(Cancellable.class, "o", 1, true, boundary, e -> seen.add("skipped"));
        bus.register(
                Cancellable.class,
                "o",
                2,
                false,
                boundary,
                e -> seen.add("b:" + ((Cancellable) e).cancelled));
        Cancellable event = new Cancellable();
        event.cancelled = true;

        bus.postVetoed(Cancellable.class, event, e -> ((Cancellable) e).cancelled = true);

        assertThat(seen).containsExactly("a:true", "b:true");
        assertThat(event.cancelled).isTrue();
    }

    @Test
    void postVetoedDoesNotHideAPluginException() {
        List<Throwable> failures = new ArrayList<>();
        FailureBoundary own = FailureBoundary.withDefaults("P", System.getLogger("test"), b -> {});
        List<String> seen = new ArrayList<>();
        bus.register(
                Cancellable.class,
                "o",
                0,
                false,
                own,
                e -> {
                    ((Cancellable) e).cancelled = false;
                    throw new IllegalStateException("boom");
                });
        bus.register(Cancellable.class, "o", 1, false, own, e -> seen.add("next"));
        Cancellable event = new Cancellable();
        event.cancelled = true;

        bus.postVetoed(Cancellable.class, event, e -> ((Cancellable) e).cancelled = true);

        assertThat(seen).containsExactly("next");
        assertThat(event.cancelled).isTrue();
        assertThat(failures).isEmpty();
    }
}
