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

import com.condation.modules.api.Context;
import com.condation.modules.api.ExtensionPoint;
import com.condation.modules.api.ModuleManager;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedAPIExtensionTest {

	private static final String EXAMPLE_EXTENSION = "fixtures.example.ExampleExtension";

	@TempDir
	Path tempDir;

	@Test
	void skipsExtensionWhenRequiredModuleIsMissing() throws Exception {
		createExampleProvider(createExampleApi());
		try (ModuleManager manager = createManager()) {
			assertTrue(manager.activateModule("module2"));

			Class<? extends ExtensionPoint> extensionClass =
					moduleClassLoader(manager, "module2").loadClass(EXAMPLE_EXTENSION).asSubclass(ExtensionPoint.class);

			assertFalse(manager.module("module2").provides(extensionClass));
			assertTrue(manager.extensions(extensionClass).isEmpty());
			assertTrue(manager.deactivateModule("module2"));
		}
	}

	@Test
	void loadsExtensionWithPayloadFromSharedAPIClassLoader() throws Exception {
		Path api = createExampleApi();
		createModule("module1", "api.exports=example-api.jar\napi.packages=fixtures.example\n", api);
		createExampleProvider(api);
		try (ModuleManager manager = createManager()) {
			assertTrue(manager.activateModule("module1"));
			assertTrue(manager.activateModule("module2"));

			Class<? extends ExtensionPoint> extensionClass =
					moduleClassLoader(manager, "module1").loadClass(EXAMPLE_EXTENSION).asSubclass(ExtensionPoint.class);
			assertSame(extensionClass, moduleClassLoader(manager, "module2").loadClass(EXAMPLE_EXTENSION));
			assertTrue(manager.module("module2").provides(extensionClass));
			var extensions = manager.extensions(extensionClass);

			assertEquals(1, extensions.size());
			Method payloadMethod = extensionClass.getMethod("payload");
			Object payload = payloadMethod.invoke(extensions.get(0));
			Method valueMethod = payload.getClass().getMethod("value");

			assertEquals("module2", valueMethod.invoke(payload));
			assertEquals(extensionClass.getClassLoader(), payload.getClass().getClassLoader());
			assertTrue(manager.deactivateModule("module2"));
			assertTrue(manager.deactivateModule("module1"));
		}
	}

	@Test
	void resolvesAnImportedTypeInAnExportedMethodSignature() throws Exception {
		Path payload = compileJar("payload", false, Map.of(
				"fixtures.payload.Payload", "package fixtures.payload; public record Payload(String value) {}"));
		Path contract = compileJar("contract", false, Map.of(
				"fixtures.contract.Contract", """
						package fixtures.contract;
						public interface Contract {
							fixtures.payload.Payload payload();
						}
						"""), tempDir.resolve("payload-classes"));
		createModule("payload", "api.exports=payload.jar\napi.packages=fixtures.payload\n", payload);
		createModule("contract", """
				api.exports=contract.jar
				api.packages=fixtures
				api.imports=payload
				dependencies=payload#1
				""", contract);
		createModule("consumer", "api.imports=contract\n");

		try (ModuleManager manager = createManager()) {
			manager.configuration().get("payload").setActive(true);
			manager.configuration().get("contract").setActive(true);
			manager.configuration().get("consumer").setActive(true);
			manager.initModules();

			Class<?> payloadClass = moduleClassLoader(manager, "payload").loadClass("fixtures.payload.Payload");
			ClassLoader consumer = moduleClassLoader(manager, "consumer");
			Class<?> contractClass = consumer.loadClass("fixtures.contract.Contract");
			assertSame(payloadClass, contractClass.getMethod("payload").getReturnType());
			assertThrows(ClassNotFoundException.class, () -> consumer.loadClass("fixtures.payload.Payload"));
		}
	}

	@Test
	void searchesTheNextImportWhenAPackageMatchesButTheClassIsMissing() throws Exception {
		Path unrelated = compileJar("unrelated", false, Map.of(
				"fixtures.other.Unrelated", "package fixtures.other; public class Unrelated {}"));
		Path payload = compileJar("payload", false, Map.of(
				"fixtures.payload.Payload", "package fixtures.payload; public record Payload(String value) {}"));
		createModule("unrelated", "api.exports=unrelated.jar\napi.packages=fixtures\n", unrelated);
		createModule("payload", "api.exports=payload.jar\napi.packages=fixtures.payload\n", payload);
		createModule("consumer", "api.imports=unrelated,payload\n");

		try (ModuleManager manager = createManager()) {
			assertTrue(manager.activateModule("unrelated"));
			assertTrue(manager.activateModule("payload"));
			assertTrue(manager.activateModule("consumer"));

			Class<?> exported = moduleClassLoader(manager, "payload").loadClass("fixtures.payload.Payload");
			assertSame(exported, moduleClassLoader(manager, "consumer").loadClass("fixtures.payload.Payload"));
		}
	}

	@Test
	void throwsIOExceptionWhenLibsDirMissing() throws Exception {
		Path module = createModule("module1", "");
		Files.delete(module.resolve("libs"));

		try (ModuleManager manager = createManager()) {
			assertThrows(IOException.class, () -> manager.activateModule("module1"));
		}
	}

	@Test
	void sharedAPILoaderRemovedAfterModuleDeactivation() throws Exception {
		createModule("module1", "api.exports=example-api.jar\napi.packages=fixtures.example\n", createExampleApi());
		try (ModuleManagerImpl manager = createManager()) {
			assertTrue(manager.activateModule("module1"));
			assertTrue(manager.sharedAPIRegistry.apiLoaders.containsKey("module1"));
			assertTrue(manager.deactivateModule("module1"));
			assertFalse(manager.sharedAPIRegistry.apiLoaders.containsKey("module1"));
			assertNull(manager.module("module1"));
		}
	}

	private Path createExampleApi() throws Exception {
		return compileJar("example-api", false, Map.of(
				EXAMPLE_EXTENSION, """
						package fixtures.example;
						public interface ExampleExtension
								extends com.condation.modules.api.ExtensionPoint<com.condation.modules.api.Context> {
							ExamplePayload payload();
						}
						""",
				"fixtures.example.ExamplePayload",
				"package fixtures.example; public record ExamplePayload(String value) {}"));
	}

	private void createExampleProvider(Path api) throws Exception {
		Path provider = compileJar("provider", true, Map.of("fixtures.provider.Provider", """
				package fixtures.provider;
				import com.condation.modules.api.BaseExtension;
				import com.condation.modules.api.Context;
				import com.condation.modules.api.annotation.Extension;
				import fixtures.example.ExampleExtension;
				import fixtures.example.ExamplePayload;

				@Extension(value = ExampleExtension.class, requires = "module1")
				public class Provider extends BaseExtension<Context> implements ExampleExtension {
					public void init() {}
					public ExamplePayload payload() { return new ExamplePayload("module2"); }
				}
				"""), tempDir.resolve("example-api-classes"));
		createModule("module2", "api.imports=module1\n", provider, api);
	}

	private Path compileJar(String name, boolean processExtensions, Map<String, String> sources, Path... dependencies)
			throws Exception {
		Path classes = tempDir.resolve(name + "-classes");
		TestCompilation.compile(classes, processExtensions, sources, dependencies);
		Path jar = tempDir.resolve(name + ".jar");
		try (var files = Files.walk(classes); var output = new JarOutputStream(Files.newOutputStream(jar))) {
			for (Path file : files.filter(Files::isRegularFile).toList()) {
				output.putNextEntry(new JarEntry(classes.relativize(file).toString().replace('\\', '/')));
				Files.copy(file, output);
				output.closeEntry();
			}
		}
		return jar;
	}

	private Path createModule(String id, String properties, Path... jars) throws IOException {
		Path directory = tempDir.resolve("modules").resolve(id);
		Path libs = Files.createDirectories(directory.resolve("libs"));
		Files.writeString(directory.resolve("module.properties"), "id=" + id + "\nversion=1\n" + properties);
		for (Path jar : jars) {
			Files.copy(jar, libs.resolve(jar.getFileName()));
		}
		return directory;
	}

	private ModuleManagerImpl createManager() {
		return (ModuleManagerImpl) ModuleManagerImpl.create(
				tempDir.resolve("modules").toFile(), tempDir.resolve("data").toFile(), new TestContext());
	}

	private ClassLoader moduleClassLoader(ModuleManager manager, String id) {
		return ((ModuleImpl) manager.module(id)).classloader;
	}

	private static class TestContext implements Context {
	}
}
