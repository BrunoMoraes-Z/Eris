// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.security.CodeSigner;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The class loader of one plugin.
 *
 * <p>Lookup order: the parent (the plugin layer: Paper API, Adventure, the binding and the
 * runtime's own packages), then the plugin's own jar, then the jars of the dependencies this plugin
 * declared with {@code join-classpath} (ADR-007), and last the jars of every other loaded plugin:
 * the lookup of Paper's legacy global group ({@code PaperClassLoaderStorage}), on which plugins
 * such as Vault rely to find an optional plugin's classes by name (ADR-007 amendment).
 *
 * <p>Subclasses add the interfaces the Paper API expects of a loader.
 */
public class PluginClassLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private final String pluginName;
    private final List<String> visibleDependencies;
    private final Function<String, PluginClassLoader> registry;
    private final PluginClassTransformer transformer;
    private final URL jarUrl;
    private final ParentPolicy.Overlay overlay;
    private final boolean gated;
    private final boolean paperIdentity;
    private final boolean spigotConfig;
    private volatile Supplier<Collection<PluginClassLoader>> globalGroup = List::of;
    private volatile LibraryClassLoader libraries;

    /**
     * @param pluginName the owning plugin
     * @param jar the plugin jar
     * @param parent the plugin layer loader
     * @param visibleDependencies names of the plugins whose classes this plugin may load
     * @param registry resolves a plugin name to its loader, or null when it is not loaded
     */
    public PluginClassLoader(
            String pluginName,
            Path jar,
            ClassLoader parent,
            List<String> visibleDependencies,
            Function<String, PluginClassLoader> registry)
            throws MalformedURLException {
        this(
                pluginName,
                jar,
                parent,
                visibleDependencies,
                registry,
                PluginClassTransformer.IDENTITY);
    }

    /**
     * @param transformer rewrites class bytes before they are defined; {@link
     *     PluginClassTransformer#IDENTITY} keeps the unmodified {@code URLClassLoader} path
     */
    public PluginClassLoader(
            String pluginName,
            Path jar,
            ClassLoader parent,
            List<String> visibleDependencies,
            Function<String, PluginClassLoader> registry,
            PluginClassTransformer transformer)
            throws MalformedURLException {
        super(pluginName, new URL[] {jar.toUri().toURL()}, parent);
        this.pluginName = pluginName;
        this.visibleDependencies = List.copyOf(visibleDependencies);
        this.registry = registry;
        this.transformer = transformer;
        this.jarUrl = jar.toUri().toURL();
        this.overlay =
                parent instanceof PluginLayerLoader layer
                        ? layer.policy().overlayFor(pluginName)
                        : null;
        // Only a layer parent defines what is grant-gated; a bare parent (tests) has no grants.
        this.gated = parent instanceof PluginLayerLoader;
        // ADR-035 item 2: only the plugins the admin listed are told the server is Paper.
        this.paperIdentity =
                parent instanceof PluginLayerLoader layer
                        && layer.policy().paperIdentity(pluginName);
        // ADR-035 Amendment E: only the plugins whose decision says so are told it is Spigot.
        this.spigotConfig =
                parent instanceof PluginLayerLoader layer
                        && layer.policy().spigotConfig(pluginName);
    }

    /**
     * Sets the loaders of the other loaded plugins, searched last (Paper's legacy global group).
     */
    public final void globalGroup(Supplier<Collection<PluginClassLoader>> group) {
        this.globalGroup = group;
    }

    /** The owning plugin's name. */
    public final String pluginName() {
        return pluginName;
    }

    /**
     * Sets this plugin's libraries (ADR-026), consulted after the plugin's own jar and before its
     * dependencies, as Paper's {@code PluginClassLoader} does. Closed with this loader. Call before
     * the plugin's first class is loaded.
     */
    public final void libraries(LibraryClassLoader libraries) {
        this.libraries = libraries;
    }

    /** The libraries loader, or null when the plugin declares none. */
    public final LibraryClassLoader libraries() {
        return libraries;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (ParentPolicy.hiddenClass(name)) {
            throw new ClassNotFoundException(name);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                try {
                    loaded = getParent().loadClass(name);
                } catch (ClassNotFoundException ignored) {
                    // Not in the plugin layer: try this plugin's grant, then its jar, then its
                    // declared dependencies.
                    loaded = overlay == null ? null : overlay.find(name);
                    if (loaded == null && overlay == null && gated) {
                        loaded = gateStub(name);
                    }
                    if (loaded == null && paperIdentity) {
                        loaded = stub(name, ParentPolicy.PAPER_IDENTITY_STUBS);
                    }
                    if (loaded == null && spigotConfig) {
                        loaded = stub(name, List.of(ParentPolicy.SPIGOT_CONFIG_STUB));
                    }
                    if (loaded == null) {
                        try {
                            loaded = findClass(name);
                        } catch (ClassNotFoundException own) {
                            try {
                                loaded = fromLibrariesOrDependencies(name, own);
                            } catch (ClassNotFoundException missing) {
                                throw withGrantHint(name, missing);
                            }
                        }
                    }
                }
            }
            if (resolve) {
                resolveClass(loaded);
            }
            return loaded;
        }
    }

    /**
     * The facade name every plugin may load (see {@link ParentPolicy#GATE_STUB}): defined from the
     * layer's resource for a plugin without the grant, null for any other name.
     */
    private Class<?> gateStub(String name) {
        return stub(name, List.of(ParentPolicy.GATE_STUB));
    }

    /** Defines {@code name} from the gate stub resources when it is one of {@code allowed}. */
    private Class<?> stub(String name, List<String> allowed) {
        if (!allowed.contains(name)) {
            return null;
        }
        String path = ParentPolicy.GATE_STUB_RESOURCE_ROOT + name.replace('.', '/') + ".class";
        try (var in = getParent().getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            byte[] bytes = in.readAllBytes();
            return defineClass(name, bytes, 0, bytes.length);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The transformer seam. With {@link PluginClassTransformer#IDENTITY} this is the plain {@code
     * URLClassLoader} lookup; otherwise the class file is read, transformed and defined here with
     * the jar as its code source, so plugins still find their own jar through the protection
     * domain.
     */
    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        if (transformer == PluginClassTransformer.IDENTITY) {
            return super.findClass(name);
        }
        String path = name.replace('.', '/') + ".class";
        URL resource = findResource(path);
        if (resource == null) {
            throw new ClassNotFoundException(name);
        }
        byte[] original;
        try {
            // No shared JarFile cache: closing this loader must release the jar (Windows locks it).
            var connection = resource.openConnection();
            connection.setUseCaches(false);
            try (var in = connection.getInputStream()) {
                original = in.readAllBytes();
            }
        } catch (IOException e) {
            throw new ClassNotFoundException(name, e);
        }
        byte[] bytes;
        try {
            bytes = transformer.transform(name, original);
        } catch (RuntimeException e) {
            ClassFormatError error =
                    new ClassFormatError(
                            "The class transformer failed on "
                                    + name
                                    + " of plugin "
                                    + pluginName
                                    + ": "
                                    + e);
            error.initCause(e);
            throw error;
        }
        if (bytes == null) {
            throw new ClassFormatError(
                    "The class transformer returned no bytes for "
                            + name
                            + " of plugin "
                            + pluginName);
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0 && getDefinedPackage(name.substring(0, dot)) == null) {
            definePackageFromManifest(name.substring(0, dot));
        }
        return defineClass(
                name, bytes, 0, bytes.length, new CodeSource(jarUrl, (CodeSigner[]) null));
    }

    /**
     * Defines {@code packageName} the way {@code URLClassLoader} does for a jar: from the jar's
     * manifest (implementation and specification attributes, sealing) with the jar as the code
     * source URL, so {@code Package#getImplementationVersion} does not change with the seam.
     */
    private void definePackageFromManifest(String packageName) {
        java.util.jar.Manifest manifest = null;
        try (java.util.jar.JarFile jarFile =
                new java.util.jar.JarFile(java.nio.file.Path.of(jarUrl.toURI()).toFile())) {
            manifest = jarFile.getManifest();
        } catch (IOException | java.net.URISyntaxException | RuntimeException e) {
            // No readable manifest: the package is defined without attributes.
        }
        try {
            if (manifest == null) {
                definePackage(packageName, null, null, null, null, null, null, null);
            } else {
                definePackage(packageName, manifest, jarUrl);
            }
        } catch (IllegalArgumentException alreadyDefined) {
            // Defined concurrently by another thread.
        }
    }

    /** Names the grant when a Minecraft or facade class is missing for a plugin without it. */
    private ClassNotFoundException withGrantHint(String name, ClassNotFoundException missing) {
        String hint = gated && overlay == null ? ParentPolicy.grantHint(name, pluginName) : null;
        return hint == null
                ? missing
                : new ClassNotFoundException(name + " (" + hint + ")", missing);
    }

    /**
     * After the own jar: this plugin's libraries (Paper: {@code libraryLoader.loadClass}), then the
     * declared dependencies, which a dependent sees with their libraries (Paper's group lookup
     * passes {@code checkLibraries} for a dependency), then every other plugin's own jar.
     */
    private Class<?> fromLibrariesOrDependencies(String name, ClassNotFoundException own)
            throws ClassNotFoundException {
        LibraryClassLoader current = libraries;
        if (current != null) {
            try {
                return current.loadClass(name);
            } catch (ClassNotFoundException notInLibraries) {
                // Not in this plugin's libraries either.
            }
        }
        return fromDependencies(name, own);
    }

    private Class<?> fromDependencies(String name, ClassNotFoundException own)
            throws ClassNotFoundException {
        for (String dependency : visibleDependencies) {
            PluginClassLoader other = registry.apply(dependency);
            if (other != null && other != this) {
                Class<?> found = other.findOwnClass(name);
                if (found == null) {
                    found = other.findLibraryClass(name);
                }
                if (found != null) {
                    return found;
                }
            }
        }
        String resource = name.replace('.', '/') + ".class";
        for (PluginClassLoader other : globalGroup.get()) {
            // Only classes that are in the other plugin's jar: a class it got from a grant or the
            // gate stub (defined by its loader too) must never leak to a plugin without the grant.
            if (other != this && other.findResource(resource) != null) {
                Class<?> found = other.findOwnClass(name);
                if (found != null) {
                    return found;
                }
            }
        }
        throw own;
    }

    /** Loads {@code name} from this plugin's library jars only, or returns null. */
    public final Class<?> findLibraryClass(String name) {
        LibraryClassLoader current = libraries;
        return current == null ? null : current.ownClass(name);
    }

    /** Loads {@code name} from this plugin's jar only, or returns null. Used by dependents. */
    public final Class<?> findOwnClass(String name) {
        // A gate or identity stub is defined here by the loader, not read from the jar: it must not
        // be handed to a dependent, which has no right to it (ADR-035 item 2, ADR-012 amendment).
        if (ParentPolicy.PAPER_IDENTITY_STUBS.contains(name)
                || name.equals(ParentPolicy.GATE_STUB)
                || name.equals(ParentPolicy.SPIGOT_CONFIG_STUB)) {
            if (findResource(name.replace('.', '/') + ".class") == null) {
                return null;
            }
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                return loaded;
            }
            try {
                return findClass(name);
            } catch (ClassNotFoundException e) {
                return null;
            }
        }
    }

    /**
     * The plugin's own jar and the parent first, then the libraries ({@code getResource} of Paper's
     * loaders asks the library loader after the plugin's jar).
     */
    @Override
    public URL getResource(String name) {
        if (ParentPolicy.hiddenResource(name)) {
            return null;
        }
        URL found = super.getResource(name);
        LibraryClassLoader current = libraries;
        return found == null && current != null ? current.ownResource(name) : found;
    }

    /** Every match: the parent and the plugin's jar, then the library jars. */
    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
        if (ParentPolicy.hiddenResource(name)) {
            return Collections.emptyEnumeration();
        }
        Enumeration<URL> base = super.getResources(name);
        LibraryClassLoader current = libraries;
        if (current == null) {
            return base;
        }
        List<URL> all = new ArrayList<>(Collections.list(base));
        all.addAll(Collections.list(current.ownResources(name)));
        return Collections.enumeration(all);
    }

    @Override
    public void close() throws IOException {
        LibraryClassLoader current = libraries;
        try {
            super.close();
        } finally {
            if (current != null) {
                current.close();
            }
        }
    }
}
