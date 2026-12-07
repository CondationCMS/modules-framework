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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExtensionAnnotationProcessorTest {

	@TempDir
	Path classes;

	@Test
	void removesObsoleteRequirementsOnIncrementalCompilation() throws Exception {
		TestCompilation.compile(classes, true, Map.of(
				"fixtures.First", provider("First", ", requires = \"module1\""),
				"fixtures.Second", provider("Second", ", requires = \"module2\"")));
		assertEquals(Map.of("fixtures.First", "module1", "fixtures.Second", "module2"), requirements());

		TestCompilation.compile(classes, true, Map.of("fixtures.First", provider("First", "")));
		assertEquals(Map.of("fixtures.Second", "module2"), requirements());

		TestCompilation.compile(classes, true, Map.of("fixtures.Second", provider("Second", "")));
		assertEquals(Map.of(), requirements());
	}

	private Properties requirements() throws Exception {
		var metadata = classes.resolve("META-INF/condation/extensions/" + ExtensionPoint.class.getName() + ".properties");
		var properties = new Properties();
		try (var input = Files.newInputStream(metadata)) {
			properties.load(input);
		}
		return properties;
	}

	private String provider(String className, String requirements) {
		return """
				package fixtures;
				import com.condation.modules.api.BaseExtension;
				import com.condation.modules.api.Context;
				import com.condation.modules.api.ExtensionPoint;
				import com.condation.modules.api.annotation.Extension;

				@Extension(value = ExtensionPoint.class%s)
				public class %s extends BaseExtension<Context> {
					public void init() {}
				}
				""".formatted(requirements, className);
	}
}
