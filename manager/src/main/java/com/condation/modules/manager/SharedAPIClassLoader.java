package com.condation.modules.manager;

/*-
 * #%L
 * modules-manager
 * %%
 * Copyright (C) 2023 - 2026 CondationCMS
 * %%
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU General Public
 * License along with this program.  If not, see
 * <http://www.gnu.org/licenses/gpl-3.0.html>.
 * #L%
 */
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;

final class SharedAPIClassLoader extends URLClassLoader {

	static {
		registerAsParallelCapable();
	}

	private final List<String> apiPackages;
	private final List<String> apiImports;
	private final SharedAPIRegistry registry;

	SharedAPIClassLoader(final URL[] urls, final ClassLoader parent, final List<String> apiPackages,
			final List<String> apiImports, final SharedAPIRegistry registry) {
		super(urls, parent);
		this.registry = registry;
		this.apiImports = List.copyOf(apiImports);
		this.apiPackages = new ArrayList<>();
		if (apiPackages != null) {
			apiPackages.stream()
					.filter(packageName -> packageName != null && !packageName.isBlank())
					.map(String::trim)
					.map(packageName -> !packageName.endsWith(".") ? packageName + "." : packageName)
					.forEach(this.apiPackages::add);
		}
	}

	private boolean isAllowed(final String name) {
		for (String packageName : apiPackages) {
			if (name.startsWith(packageName)) {
				return true;
			}
		}
		return false;
	}

	Class<?> findExportedClass(final String name) {
		if (!isAllowed(name)) {
			return null;
		}
		Class<?> loadedClass = findLoadedClass(name);
		if (loadedClass != null) {
			return loadedClass.getClassLoader() == this ? loadedClass : null;
		}
		try {
			return findClass(name);
		} catch (ClassNotFoundException ex) {
			return null;
		}
	}

	@Override
	protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
		// Linking an exported class can enter another loader in the same registry.
		synchronized (registry) {
			Class<?> clazz = findLoadedClass(name);
			if (clazz == null) {
				clazz = findExportedClass(name);
			}
			if (clazz == null) {
				clazz = registry.findImportedClass(apiImports, name);
			}
			if (clazz == null) {
				return super.loadClass(name, resolve);
			}
			if (resolve) {
				resolveClass(clazz);
			}
			return clazz;
		}
	}
}
