/*******************************************************************************
 * Copyright 2026 Alex Vigdor
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *******************************************************************************/
package com.bigcloud.djomo.test;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.Model;
import com.bigcloud.djomo.api.ModelContext;
import com.bigcloud.djomo.api.ModelFactory;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.object.BuilderModel;

/**
 * Tests for builder selection when a type exposes two eligible builder factory
 * methods with different return types. A factory method is eligible when it is
 * a static zero-arg method whose name contains "builder", and whose return
 * type declares an accessible zero-arg {@code build()} method returning the
 * modeled type.
 *
 * <p>
 * The selection rule under test: the first eligible factory method in
 * {@link Class#getMethods()} order wins, consistently across the reflective
 * {@link BuilderModel} path ({@link com.bigcloud.djomo.object.ObjectModelFactory})
 * and the JDK 24 generated model path
 * ({@link com.bigcloud.djomo.object.ObjectModelGenerator}, active under the
 * MRJAR test environment). The chosen builder must be the same in both: its
 * setters define the registered field keys, and its factory method supplies the
 * maker.
 */
public class DualBuilderSelectionTest {

	/**
	 * A shape with two eligible builder factory methods returning different
	 * builder types. The builders expose different setters, so the registered
	 * field keys reveal which builder was chosen.
	 */
	public static class DualBuilderShape {
		public String one;
		public String two;

		public static FirstBuilder builder() {
			return new FirstBuilder();
		}

		public static SecondBuilder newBuilder() {
			return new SecondBuilder();
		}

		public static class FirstBuilder {
			private final DualBuilderShape shape = new DualBuilderShape();

			public FirstBuilder setOne(String value) {
				shape.one = value;
				return this;
			}

			public DualBuilderShape build() {
				return shape;
			}
		}

		public static class SecondBuilder {
			private final DualBuilderShape shape = new DualBuilderShape();

			public SecondBuilder setTwo(String value) {
				shape.two = value;
				return this;
			}

			public DualBuilderShape build() {
				return shape;
			}
		}
	}

	/**
	 * The eligible builder factory methods of {@link DualBuilderShape}, in
	 * getMethods() order, applying the same eligibility rules as
	 * {@link com.bigcloud.djomo.object.ObjectModelFactory}.
	 */
	private static List<Method> eligibleBuilderMethods() {
		List<Method> eligible = new ArrayList<>();
		for (Method method : DualBuilderShape.class.getMethods()) {
			String name = method.getName();
			if (Modifier.isStatic(method.getModifiers())
					&& (name.contains("builder") || name.contains("Builder"))
					&& method.getParameterCount() == 0 && method.trySetAccessible()) {
				Class<?> bc = method.getReturnType();
				try {
					Method bm = bc.getDeclaredMethod("build");
					if (bm != null && bm.getReturnType().equals(DualBuilderShape.class)
							&& bm.trySetAccessible()) {
						eligible.add(method);
					}
				} catch (NoSuchMethodException | SecurityException e1) {
					// not an eligible builder factory for this type
				}
			}
		}
		return eligible;
	}

	/**
	 * The normalized field keys registered by a builder class's single-arg
	 * setter methods, mirroring {@link BuilderModel#initFields}.
	 */
	private static TreeSet<String> setterKeys(Class<?> builderClass) {
		TreeSet<String> keys = new TreeSet<>();
		for (Method method : builderClass.getMethods()) {
			if (Modifier.isStatic(method.getModifiers()) || method.getParameterCount() != 1) {
				continue;
			}
			String name = method.getName();
			if ("wait".equals(name) || "equals".equals(name)) {
				continue;
			}
			if (name.startsWith("set") && name.length() > 3 && Character.isUpperCase(name.charAt(3))) {
				name = name.substring(3, 4).toLowerCase().concat(name.substring(4));
			}
			keys.add(name);
		}
		return keys;
	}

	private static TreeSet<String> fieldKeys(ObjectModel<?> model) {
		TreeSet<String> keys = new TreeSet<>();
		for (Field field : model.fields()) {
			keys.add(String.valueOf(field.key()));
		}
		return keys;
	}

	/**
	 * Sanity check on the test shape: exactly two eligible builder factory
	 * methods, with different return types.
	 */
	@Test
	public void testShapeHasTwoEligibleBuilderMethods() {
		List<Method> eligible = eligibleBuilderMethods();
		Assert.assertEquals(eligible.size(), 2,
				"expected two eligible builder factory methods");
		Assert.assertNotEquals(eligible.get(0).getReturnType(), eligible.get(1).getReturnType(),
				"the eligible builder methods must have different return types");
	}

	/**
	 * The chosen builder must be the same whether the model is the literal
	 * reflective {@link BuilderModel} or the JDK 24 generated subclass: the
	 * first eligible factory method in getMethods() order supplies both the
	 * registered fields and the maker.
	 */
	@Test
	public void testDualBuilderSelectionConsistent() {
		Class<?> chosenBuilder = eligibleBuilderMethods().get(0).getReturnType();
		TreeSet<String> expectedKeys = setterKeys(chosenBuilder);
		// The two candidate builders must be observably different.
		Assert.assertNotEquals(expectedKeys, setterKeys(eligibleBuilderMethods().get(1).getReturnType()));

		// The model under test: generated under the MRJAR on JDK 24+, literal
		// elsewhere. And a dedicated factory that always produces the literal
		// reflective BuilderModel.
		List<Models> modelSources = List.of(new Models(), literalBuilderModels());
		for (Models models : modelSources) {
			ObjectModel<?> model = (ObjectModel<?>) models.get(DualBuilderShape.class);
			// The registered fields are exactly the chosen builder's setters.
			Assert.assertEquals(fieldKeys(model), expectedKeys,
					"registered field keys for " + model.getClass().getName());
			// The maker comes from the chosen builder.
			Object maker = model.maker();
			Assert.assertEquals(maker.getClass(), chosenBuilder,
					"maker builder for " + model.getClass().getName());
			// Values written through the model's fields reach the built
			// instance through the chosen builder only.
			for (Field field : model.fields()) {
				field.set(maker, "v-" + field.key());
			}
			DualBuilderShape built = (DualBuilderShape) model.make(maker);
			Assert.assertNotNull(built);
			if (chosenBuilder == DualBuilderShape.FirstBuilder.class) {
				Assert.assertEquals(built.one, "v-one");
				Assert.assertNull(built.two);
			} else {
				Assert.assertEquals(built.two, "v-two");
				Assert.assertNull(built.one);
			}
		}
	}

	/**
	 * A Models whose DualBuilderShape model is always the literal reflective
	 * BuilderModel (no JDK 24 generation), built with the first eligible
	 * builder factory method - the selection rule under test.
	 */
	private static Models literalBuilderModels() {
		return Models.builder()
				.factory(DualBuilderShape.class, new ModelFactory() {
					@Override
					public Model<?> create(Type type, ModelContext context) {
						try {
							Method builderMethod = eligibleBuilderMethods().get(0);
							MethodHandles.Lookup lookup = MethodHandles.publicLookup();
							MethodHandle builderHandle = lookup.unreflect(builderMethod);
							MethodHandle buildHandle = lookup
									.unreflect(builderMethod.getReturnType().getMethod("build"));
							return new BuilderModel<DualBuilderShape>(DualBuilderShape.class, context,
									builderHandle, buildHandle);
						} catch (ReflectiveOperationException e) {
							throw new RuntimeException(e);
						}
					}
				})
				.build();
	}

	/**
	 * Guard against silent fallback: when running on JDK 24+ with the djomo
	 * classes loaded from the multi-release jar (the failsafe environment),
	 * the dual-builder shape must resolve to a generated model subclass. In
	 * other environments the generation is inert and there is nothing to
	 * assert.
	 */
	@Test
	public void testGeneratedModelActiveUnderMrJar() {
		boolean fromJar = false;
		try {
			var location = Json.class.getProtectionDomain().getCodeSource().getLocation();
			fromJar = location != null && String.valueOf(location).endsWith(".jar");
		} catch (SecurityException ignored) {
		}
		if (Runtime.version().feature() < 24 || !fromJar) {
			return;
		}
		Models models = new Models();
		ObjectModel<?> model = (ObjectModel<?>) models.get(DualBuilderShape.class);
		Assert.assertTrue(model.getClass().getSimpleName().startsWith("DjomoModel_"),
				"expected a generated model subclass but got " + model.getClass().getName());
	}
}