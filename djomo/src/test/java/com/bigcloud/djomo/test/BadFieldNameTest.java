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

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.annotation.Property;

import lombok.Builder;
import lombok.Value;

/**
 * Round-trip tests for property names containing characters that require JSON
 * escaping: quotes, backslashes, and control characters. The logical property
 * name is what the parser looks up; the pre-escaped representation is only the
 * writer-facing form, so serialization and parsing must agree on the logical
 * name.
 * <p>
 * The class name ends in {@code Test} so these tests run in both the surefire
 * phase (literal field lookup) and the failsafe phase against the packaged
 * multi-release jar (bytecode-generated field lookup).
 */
public class BadFieldNameTest {

	Json json = new Json();

	public static record QuoteNameRecord(@Property("foo\"bar") String foo) {
	};

	public static record BackslashNameRecord(@Property("foo\\bar") String foo) {
	};

	public static record ControlCharNameRecord(@Property("foo\n\t\u0001bar") String foo) {
	};

	public static record EscapedNameRecord(@Property("\n\f\t\r\b\u0001\u001F foo\\-\"bar") String foo) {
	};

	@Value
	@Builder
	public static class QuoteNameBean {
		@Property("foo\"bar")
		String foo;
	}

	@Value
	@Builder
	public static class EscapedNameAliasBean {
		@Property(value = "foo", alias = { "a\"b", "c\\d", "e\nf" })
		String foo;
	}

	@Test
	public void testQuoteNameRoundTrip() {
		QuoteNameRecord orig = new QuoteNameRecord("val");
		var rt = json.fromString(json.toString(orig), QuoteNameRecord.class);
		Assert.assertEquals(rt.foo(), "val");
	}

	@Test
	public void testBackslashNameRoundTrip() {
		BackslashNameRecord orig = new BackslashNameRecord("val");
		var rt = json.fromString(json.toString(orig), BackslashNameRecord.class);
		Assert.assertEquals(rt.foo(), "val");
	}

	@Test
	public void testControlCharNameRoundTrip() {
		ControlCharNameRecord orig = new ControlCharNameRecord("val");
		var rt = json.fromString(json.toString(orig), ControlCharNameRecord.class);
		Assert.assertEquals(rt.foo(), "val");
	}

	@Test
	public void testEscapedNameRoundTrip() {
		EscapedNameRecord orig = new EscapedNameRecord("val");
		var rt = json.fromString(json.toString(orig), EscapedNameRecord.class);
		Assert.assertEquals(rt.foo(), "val");
	}

	@Test
	public void testQuoteNameBeanRoundTrip() {
		QuoteNameBean orig = QuoteNameBean.builder().foo("val").build();
		var rt = json.fromString(json.toString(orig), QuoteNameBean.class);
		Assert.assertEquals(rt.getFoo(), "val");
	}

	@Test
	public void testEscapedNameAliasRoundTrip() {
		EscapedNameAliasBean orig = EscapedNameAliasBean.builder().foo("val").build();
		String str = json.toString(orig);
		Assert.assertEquals(str, "{\"foo\":\"val\"}");
		Assert.assertEquals(json.fromString("{\"a\\\"b\":\"val\"}", EscapedNameAliasBean.class).getFoo(), "val");
		Assert.assertEquals(json.fromString("{\"c\\\\d\":\"val\"}", EscapedNameAliasBean.class).getFoo(), "val");
		Assert.assertEquals(json.fromString("{\"e\\nf\":\"val\"}", EscapedNameAliasBean.class).getFoo(), "val");
		var rt = json.fromString(str, EscapedNameAliasBean.class);
		Assert.assertEquals(rt.getFoo(), "val");
	}
}