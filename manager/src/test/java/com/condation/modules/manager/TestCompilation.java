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

import com.condation.modules.api.ExtensionPoint;
import com.condation.modules.api.annotation.ExtensionAnnotationProcessor;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

import static org.junit.jupiter.api.Assertions.assertTrue;

final class TestCompilation {

	private TestCompilation() {
	}

	static void compile(Path output, boolean processExtensions, Map<String, String> sources, Path... dependencies)
			throws Exception {
		Files.createDirectories(output);
		var compiler = ToolProvider.getSystemJavaCompiler();
		var diagnostics = new DiagnosticCollector<JavaFileObject>();
		try (var files = compiler.getStandardFileManager(diagnostics, null, null)) {
			List<Path> classpath = new ArrayList<>();
			classpath.add(Path.of(ExtensionPoint.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
			classpath.addAll(Arrays.asList(dependencies));
			files.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath);
			files.setLocationFromPaths(StandardLocation.CLASS_OUTPUT, List.of(output));
			List<String> options = List.of(processExtensions ? "-proc:full" : "-proc:none");
			var sourceFiles = sources.entrySet().stream().map(source -> new SimpleJavaFileObject(
					URI.create("string:///" + source.getKey().replace('.', '/') + ".java"), JavaFileObject.Kind.SOURCE) {
				@Override
				public CharSequence getCharContent(boolean ignoreEncodingErrors) {
					return source.getValue();
				}
			}).toList();
			var task = compiler.getTask(null, files, diagnostics, options, null, sourceFiles);
			if (processExtensions) {
				task.setProcessors(List.of(new ExtensionAnnotationProcessor()));
			}
			assertTrue(task.call(), () -> diagnostics.getDiagnostics().toString());
		}
	}
}
