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

import java.util.LinkedHashMap;
import java.util.Map;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;

/**
 * Tests for serialization of Object-typed values (AnyModel). A bare
 * java.lang.Object instance carries no structure and serializes as an empty
 * JSON object {}, rather than recursing until StackOverflowError; values with
 * a concrete runtime type still serialize through their own models.
 */
public class AnyModelTest {

	public static class Box {
		public Object value;
	}

	@Test
	public void testBareObjectValueSerializesAsEmptyObject() {
		Json json = new Json();
		Box box = new Box();
		box.value = new Object();
		Assert.assertEquals(json.toString(box), "{\"value\":{}}");
		Assert.assertEquals(json.toString(new Object()), "{}");
	}

	@Test
	public void testObjectTypedFieldWithConcreteValues() {
		Json json = new Json();
		Box box = new Box();
		box.value = "str";
		Assert.assertEquals(json.toString(box), "{\"value\":\"str\"}");
		box.value = 42;
		Assert.assertEquals(json.toString(box), "{\"value\":42}");
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("k", "v");
		box.value = map;
		Assert.assertEquals(json.toString(box), "{\"value\":{\"k\":\"v\"}}");
		box.value = null;
		Assert.assertEquals(json.toString(box), "{\"value\":null}");
	}

	@Test
	public void testObjectTypedFieldRoundTrip() {
		Json json = new Json();
		Box box = new Box();
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("k", "v");
		box.value = map;
		String str = json.toString(box);
		Box back = json.fromString(str, Box.class);
		Assert.assertEquals(back.value, map);
	}

	@Test
	public void testBareObjectValueRoundTrip() {
		Json json = new Json();
		Box box = new Box();
		box.value = new Object();
		String str = json.toString(box);
		Assert.assertEquals(str, "{\"value\":{}}");
		Box back = json.fromString(str, Box.class);
		Assert.assertTrue(back.value instanceof Map, "expected empty map, got " + back.value);
		Assert.assertTrue(((Map<?, ?>) back.value).isEmpty());
	}
}