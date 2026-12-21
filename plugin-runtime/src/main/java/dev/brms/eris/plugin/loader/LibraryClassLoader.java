// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * The libraries of one plugin (ADR-026): a loader over the resolved jars whose parent is the plugin
 * layer, as on Paper (its library loader's parent is the server loader). A library therefore sees
 * the Paper API and the layer's classes, never the plugin's own, and the layer wins when both have
 * a class. It is created only for a plugin that declares libraries, and closed with that plugin.
 */
public final class LibraryClassLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    /**
     * @param plugin the owning plugin's name
     * @param jars the resolved jars in declaration order
     * @param layer the plugin layer loader
     */
    public LibraryClassLoader(String plugin, List<Path> jars, ClassLoader layer)
            throws MalformedURLException {
        super("libraries:" + plugin, urls(jars), layer);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (ParentPolicy.hiddenClass(name)) {
            throw new ClassNotFoundException(name);
        }
        return super.loadClass(name, resolve);
    }

    @Override
    public URL getResource(String name) {
        return ParentPolicy.hiddenResource(name) ? null : super.getResource(name);
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
        return ParentPolicy.hiddenResource(name)
                ? Collections.emptyEnumeration()
                : super.getResources(name);
    }

    private static URL[] urls(List<Path> jars) throws MalformedURLException {
        URL[] urls = new URL[jars.size()];
        for (int i = 0; i < urls.length; i++) {
            urls[i] = jars.get(i).toUri().toURL();
        }
        return urls;
    }

    /**
     * A class from the library jars themselves, or null. Used when another plugin that depends on
     * this one asks for a class (Paper lets a dependent see a dependency's libraries).
     */
    Class<?> ownClass(String name) {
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

    /** A resource of the library jars only (not the layer's). */
    URL ownResource(String name) {
        return findResource(name);
    }

    /** Resources of the library jars only (not the layer's). */
    Enumeration<URL> ownResources(String name) throws IOException {
        Enumeration<URL> found = findResources(name);
        return found == null ? Collections.emptyEnumeration() : found;
    }
}
