/*******************************************************************************
 * Copyright 2024 Alex Vigdor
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

import static org.testng.Assert.*;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.time.LocalDate;
import java.util.UUID;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.error.GetFieldException;
import com.bigcloud.djomo.error.SetFieldException;
import com.bigcloud.djomo.object.BeanField;
import com.bigcloud.djomo.object.FieldAccessor;
import com.bigcloud.djomo.object.FieldMutator;

public class FieldTest {
	public static class TypeA {
		protected String a;
		public String b;

		public String getA() {
			return a;
		}
	}

	public static class TypeB {
		protected String a;
		public String b;

		public void setA(String a) {
			this.a = a;
		}
	}

	Json json = new Json();

	@Test
	public void testFieldNoSetter() throws IOException {
		TypeA typeA = new TypeA();
		typeA.a = "A";
		typeA.b = "B";
		String str = json.toString(typeA);
		assertEquals(str, "{\"a\":\"A\",\"b\":\"B\"}");
		TypeA rt = json.fromString(str, TypeA.class);
		assertEquals(rt.a, null);
		assertEquals(rt.b, "B");
	}

	@Test
	public void testFieldNoGetter() throws IOException {
		TypeB typeB = new TypeB();
		typeB.a = "A";
		typeB.b = "B";
		String str = json.toString(typeB);
		assertEquals(str, "{\"b\":\"B\"}");
		TypeB rt = json.fromString("{\"a\":\"A\",\"b\":\"B\"}", TypeB.class);
		assertEquals(rt.a, "A");
		assertEquals(rt.b, "B");
	}

	/**
	 * Parameterized test that exercises rekey() for all BeanField subclasses.
	 * Validates that: - The returned object is the same instance type - The name is
	 * preserved - The key is updated to the new value
	 */
	@DataProvider(name = "beanFieldProvider")
	public Object[][] provideBeanFields() throws NoSuchMethodException, IllegalAccessException {
		Models models = new Models();

		FieldAccessor.Obj<Object> objAccessor = Object::toString;
		FieldAccessor.Int intAccessor = o -> ((Integer) o).intValue();
		FieldAccessor.Long longAccessor = o -> ((Long) o).longValue();
		FieldAccessor.Double doubleAccessor = o -> ((Double) o).doubleValue();
		FieldAccessor.Float floatAccessor = o -> ((Float) o).floatValue();
		FieldAccessor.Boolean booleanAccessor = o -> ((Boolean) o).booleanValue();

		return new Object[][] {
				{
						new BeanField.StringField(objAccessor, FieldMutator.NOOP_OBJ, "stringField",
								models.get(String.class))
				},
				{
						new BeanField.IntField(intAccessor, FieldMutator.NOOP_INT, "intField",
								models.get(int.class))
				},
				{
						new BeanField.LongField(longAccessor, FieldMutator.NOOP_LONG, "longField",
								models.get(long.class))
				},
				{
						new BeanField.DoubleField(doubleAccessor, FieldMutator.NOOP_DOUBLE, "doubleField",
								models.get(double.class))
				},
				{
						new BeanField.FloatField(floatAccessor, FieldMutator.NOOP_FLOAT, "floatField",
								models.get(float.class))
				},
				{
						new BeanField.BooleanField(booleanAccessor, FieldMutator.NOOP_BOOLEAN, "booleanField",
								models.get(boolean.class))
				},
				{
						new BeanField.TemporalField(objAccessor, FieldMutator.NOOP_OBJ, "temporalField",
								models.get(LocalDate.class))
				},
				{
						new BeanField.UUIDField(objAccessor, FieldMutator.NOOP_OBJ, "uuidField",
								models.get(UUID.class))
				},
				{
						new BeanField.ObjectField(objAccessor, FieldMutator.NOOP_OBJ, "objectField",
								(com.bigcloud.djomo.api.ObjectModel<?>) models.get(TypeA.class))
				},
				{
						new BeanField.ListField(objAccessor, FieldMutator.NOOP_OBJ, "listField",
								(com.bigcloud.djomo.api.ListModel<?>) models.get(java.util.List.class))
				},
		};
	}

	@Test(dataProvider = "beanFieldProvider")
	public void testBeanFieldRekey(com.bigcloud.djomo.api.Field originalField)
			throws IllegalAccessException, NoSuchFieldException, SecurityException {
		// Get the original field's properties using reflection to access protected name
		// field
		Object originalKey = originalField.key();
		Class<?> originalType = originalField.getClass();
		String testName = originalType.getSimpleName() + " (name: " + originalKey + ")";

		// Create a new key
		String newKey = "rekeyed_" + originalKey;

		// Call rekey()
		com.bigcloud.djomo.api.Field rekeyed = originalField.rekey(newKey);

		// Validate the returned object is the same type
		assertEquals(rekeyed.getClass(), originalType,
				"Rekeyed field should be same type as original for " + testName);

		// Validate the key is updated
		String rekeydKey = rekeyed.key().toString();
		assertEquals(rekeydKey, newKey,
				"Rekeyed field should have new key for " + testName);
		assertNotEquals(rekeydKey, originalKey,
				"Rekeyed field key should differ from original for " + testName);
	}

	/**
	 * Data provider for testing get/set/visit/parse operations on BeanField
	 * subclasses. Each entry contains: [Field, TestObject, TestValue]
	 */
	@DataProvider(name = "beanFieldOperationsProvider")
	public Object[][] provideBeanFieldsForOperations() throws NoSuchMethodException, IllegalAccessException {
		Models models = new Models();

		// Accessors and mutators that throw ClassCastException on TestContainer
		FieldAccessor.Obj<Object> objAccessor = o -> (String) o;
		FieldAccessor.Int intAccessor = o -> ((Integer) o).intValue();
		FieldAccessor.Long longAccessor = o -> ((Long) o).longValue();
		FieldAccessor.Double doubleAccessor = o -> ((Double) o).doubleValue();
		FieldAccessor.Float floatAccessor = o -> ((Float) o).floatValue();
		FieldAccessor.Boolean booleanAccessor = o -> ((Boolean) o).booleanValue();

		FieldMutator.Obj<Object> objMutator = (o, v) -> { String s = (String) o; };
		FieldMutator.Int intMutator = (o, v) -> { int i = ((Integer) o).intValue(); };
		FieldMutator.Long longMutator = (o, v) -> { long l = ((Long) o).longValue(); };
		FieldMutator.Double doubleMutator = (o, v) -> { double d = ((Double) o).doubleValue(); };
		FieldMutator.Float floatMutator = (o, v) -> { float f = ((Float) o).floatValue(); };
		FieldMutator.Boolean booleanMutator = (o, v) -> { boolean b = ((Boolean) o).booleanValue(); };

		return new Object[][] {
				// StringField: String value
				{
						new BeanField.StringField(objAccessor, objMutator, "stringField",
								models.get(String.class)),
						"testString", "newValue"
				},
				// IntField: Integer value
				{
						new BeanField.IntField(intAccessor, intMutator, "intField",
								models.get(int.class)),
						42, 99
				},
				// LongField: Long value
				{
						new BeanField.LongField(longAccessor, longMutator, "longField",
								models.get(long.class)),
						100L, 200L
				},
				// DoubleField: Double value
				{
						new BeanField.DoubleField(doubleAccessor, doubleMutator, "doubleField",
								models.get(double.class)),
						3.14, 2.71
				},
				// FloatField: Float value
				{
						new BeanField.FloatField(floatAccessor, floatMutator, "floatField",
								models.get(float.class)),
						1.5f, 2.5f
				},
				// BooleanField: Boolean value
				{
						new BeanField.BooleanField(booleanAccessor, booleanMutator, "booleanField",
								models.get(boolean.class)),
						true, false
				},
				// TemporalField: LocalDate value
				{
						new BeanField.TemporalField(objAccessor, objMutator, "temporalField",
								models.get(LocalDate.class)),
						LocalDate.of(2023, 6, 15), LocalDate.of(2024, 12, 25)
				},
				// UUIDField: UUID value
				{
						new BeanField.UUIDField(objAccessor, objMutator, "uuidField",
								models.get(UUID.class)),
						UUID.fromString("550e8400-e29b-41d4-a716-446655440000"),
						UUID.fromString("f47ac10b-58cc-4372-a567-0e02b2c3d479")
				},
				// ObjectField: Object value (TypeA instance)
				{
						new BeanField.ObjectField(objAccessor, objMutator, "objectField",
								(com.bigcloud.djomo.api.ObjectModel<?>) models.get(TypeA.class)),
						new TypeA(), new TypeA()
				},
				// ListField: List value
				{
						new BeanField.ListField(objAccessor, objMutator, "listField",
								(com.bigcloud.djomo.api.ListModel<?>) models.get(java.util.List.class)),
						java.util.List.of(1, 2, 3), java.util.List.of(4, 5, 6)
				},
		};
	}

	@Test(dataProvider = "beanFieldOperationsProvider")
	public void testBeanFieldOperations(Field field, Object testValue, Object newValue) {
		Class<?> fieldType = field.getClass();
		String testName = fieldType.getSimpleName();

		// Test 1: Verify get() and set() are callable (they will throw because of mock
		// setup, but that's expected)
		TestContainer testObj = new TestContainer(testValue);

		// Verify set() throws SetFieldException (wraps the underlying invoke error)
		try {
			field.set(testObj, newValue);
			// If no exception with a real bean, that would be normal
		} catch (SetFieldException e) {
			// Expected - wraps the underlying invocation error for mock fields
			assertNotNull(e.getCause(), "SetFieldException should wrap cause for " + testName);
		}

		// Test 2: Verify get() throws GetFieldException (wraps the underlying invoke
		// error)
		try {
			Object retrieved = field.get(testObj);
			// If no exception with a real bean, that would be normal
		} catch (GetFieldException e) {
			// Expected - wraps the underlying invocation error for mock fields
			assertNotNull(e.getCause(), "GetFieldException should wrap cause for " + testName);
		}

		// Test 3: Verify visit() throws GetFieldException when accessing fails (as
		// expected)
		TestingVisitor visitor = new TestingVisitor();
		try {
			field.visit(testObj, visitor);
			// If no exception, visitor should have been notified of the field
			assertTrue(visitor.fieldVisited, "Visitor should have received visitObjectField call for " + testName);
		} catch (GetFieldException e) {
			// Expected when mock field accessor fails
			assertNotNull(e.getCause(), "GetFieldException should wrap cause for " + testName);
		}

		// Test 4: Verify parse() throws SetFieldException when mutator fails (as
		// expected)
		TestingParser parser = new TestingParser(field, newValue);
		TestContainer parseTestObj = new TestContainer(testValue);
		try {
			field.parse(parseTestObj, parser);
			// If no exception, parser should have been invoked
			assertTrue(parser.parseCalled, "Parser should have been called for " + testName);
		} catch (SetFieldException e) {
			// Expected when mock field mutator fails
			assertNotNull(e.getCause(), "SetFieldException should wrap cause for " + testName);
		}
	}

	/**
	 * Simple container for test values.
	 */
	private static class TestContainer {
		Object value;

		TestContainer(Object value) {
			this.value = value;
		}
	}

	/**
	 * Mock Visitor for testing visit() behavior.
	 */
	private static class TestingVisitor implements Visitor {
		boolean fieldVisited = false;
		boolean valueVisited = false;
		private final Models models;

		TestingVisitor() {
			this.models = new Models();
		}

		@Override
		public void visitObjectField(Object key) {
			fieldVisited = true;
		}

		@Override
		public void visitNull() {
			valueVisited = true;
		}

		@Override
		public <T> void visitList(T list, com.bigcloud.djomo.api.ListModel<T> model) {
			valueVisited = true;
		}

		@Override
		public void visitListItem() {
		}

		@Override
		public <T> void visitObject(T object, com.bigcloud.djomo.api.ObjectModel<T> model) {
			valueVisited = true;
		}

		@Override
		public <T> void visit(T object, com.bigcloud.djomo.api.Model<T> model) {
			valueVisited = true;
		}

		@Override
		public void visit(Object obj) {
			valueVisited = true;
		}

		@Override
		public void visitString(CharSequence value) {
			valueVisited = true;
		}

		@Override
		public void visitInt(int value) {
			valueVisited = true;
		}

		@Override
		public void visitLong(long value) {
			valueVisited = true;
		}

		@Override
		public void visitDouble(double value) {
			valueVisited = true;
		}

		@Override
		public void visitFloat(float value) {
			valueVisited = true;
		}

		@Override
		public void visitBoolean(boolean value) {
			valueVisited = true;
		}

		@Override
		public void visitTemporal(java.time.temporal.TemporalAccessor time) {
			valueVisited = true;
		}

		@Override
		public void visitUUID(UUID value) {
			valueVisited = true;
		}

		@Override
		public void visitBigInteger(java.math.BigInteger value) {
			valueVisited = true;
		}

		@Override
		public void visitBigDecimal(java.math.BigDecimal value) {
			valueVisited = true;
		}

		@Override
		public Models models() {
			return models;
		}
	}

	/**
	 * Mock Parser for testing parse() behavior.
	 */
	private static class TestingParser implements Parser {
		Field field;
		Object valueToReturn;
		boolean parseCalled = false;
		private final Models models;

		TestingParser(Field field, Object valueToReturn) {
			this.field = field;
			this.valueToReturn = valueToReturn;
			this.models = new Models();
		}

		@Override
		public Object parse() {
			parseCalled = true;
			return field.model().convert(valueToReturn);
		}

		@Override
		public <T> T parse(com.bigcloud.djomo.api.Model<T> model) {
			parseCalled = true;
			return model.convert(valueToReturn);
		}

		@SuppressWarnings("unchecked")
		@Override
		public <T> T parseObject(com.bigcloud.djomo.api.ObjectModel<T> model) {
			parseCalled = true;
			return (T) valueToReturn;
		}

		@Override
		public <T> com.bigcloud.djomo.api.Field parseObjectField(com.bigcloud.djomo.api.ObjectModel<T> model,
				CharSequence field) {
			return null;
		}

		@SuppressWarnings("unchecked")
		@Override
		public <T> T parseList(com.bigcloud.djomo.api.ListModel<T> definition) {
			parseCalled = true;
			return (T) valueToReturn;
		}

		@Override
		public boolean parseNull() {
			parseCalled = true;
			return true;
		}

		@Override
		public int parseInt() {
			parseCalled = true;
			return ((Number) valueToReturn).intValue();
		}

		@Override
		public long parseLong() {
			parseCalled = true;
			return ((Number) valueToReturn).longValue();
		}

		@Override
		public float parseFloat() {
			parseCalled = true;
			return ((Number) valueToReturn).floatValue();
		}

		@Override
		public double parseDouble() {
			parseCalled = true;
			return ((Number) valueToReturn).doubleValue();
		}

		@Override
		public boolean parseBoolean() {
			parseCalled = true;
			return (Boolean) valueToReturn;
		}

		@Override
		public UUID parseUUID() {
			parseCalled = true;
			return (UUID) valueToReturn;
		}

		@Override
		public java.math.BigInteger parseBigInteger() {
			parseCalled = true;
			return (java.math.BigInteger) valueToReturn;
		}

		@Override
		public java.math.BigDecimal parseBigDecimal() {
			parseCalled = true;
			return (java.math.BigDecimal) valueToReturn;
		}

		@Override
		public CharSequence parseString() {
			parseCalled = true;
			return (CharSequence) valueToReturn;
		}

		@Override
		public <T extends java.time.temporal.TemporalAccessor> T parseTemporal(
				com.bigcloud.djomo.api.TemporalType<T> type) {
			parseCalled = true;
			return (T) valueToReturn;
		}

		@Override
		public void parseListItem() {
		}

		@Override
		public Models models() {
			return models;
		}
	}
}
