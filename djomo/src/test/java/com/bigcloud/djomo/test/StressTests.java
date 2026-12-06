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

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import org.testng.Assert;
import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.error.ModelException;
import com.bigcloud.djomo.filter.parsers.LimitDepthParser;
import com.bigcloud.djomo.filter.visitors.LimitDepthVisitor;

public class StressTests {
	@Test(expectedExceptions = ModelException.class)
	public void testParseDepth() {
		char[] evilChars = new char[1000];
		Arrays.fill(evilChars, '[');
		Json.builder().parse(new LimitDepthParser(100)).build().fromString(new String(evilChars));
	}

	@Test(expectedExceptions = ModelException.class)
	public void testVisitDepth() {
		List l = new ArrayList();
		l.add(l);
		new Json().toString(l, new LimitDepthVisitor(100));
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEndlessString() {
		IntStream trouble = IntStream.concat(IntStream.of('"'), IntStream.generate(() -> 'a'));
		var iter = trouble.iterator();
		var inputStream = new InputStream() {
			@Override
			public int read() {
				// Mask with 0xFF to ensure values are treated as unsigned bytes (0-255)
				// so a byte value of -1 isn't mistaken for EOF (-1)
				return iter.hasNext() ? (iter.nextInt() & 0xFF) : -1;
			}
		};
		new Json().read(inputStream, String.class);
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEndlessControl() {
		IntStream trouble = IntStream.generate(() -> 1);
		var iter = trouble.iterator();
		var inputStream = new InputStream() {
			@Override
			public int read() {
				// Mask with 0xFF to ensure values are treated as unsigned bytes (0-255)
				// so a byte value of -1 isn't mistaken for EOF (-1)
				return iter.hasNext() ? (iter.nextInt() & 0xFF) : -1;
			}
		};
		new Json().read(inputStream, Long.class);
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEndlessNumber() {
		IntStream trouble = IntStream.generate(() -> '1');
		var iter = trouble.iterator();
		var inputStream = new InputStream() {
			@Override
			public int read() {
				// Mask with 0xFF to ensure values are treated as unsigned bytes (0-255)
				// so a byte value of -1 isn't mistaken for EOF (-1)
				return iter.hasNext() ? (iter.nextInt() & 0xFF) : -1;
			}
		};
		Long val = new Json().read(inputStream, Long.class);
		System.out.println(val);
	}

	@Test(expectedExceptions = ModelException.class)
	public void testEndlessNumericString() {
		IntStream trouble = IntStream.generate(() -> '1');
		var iter = trouble.iterator();
		var inputStream = new InputStream() {
			@Override
			public int read() {
				// Mask with 0xFF to ensure values are treated as unsigned bytes (0-255)
				// so a byte value of -1 isn't mistaken for EOF (-1)
				return iter.hasNext() ? (iter.nextInt() & 0xFF) : -1;
			}
		};
		String val = new Json().read(inputStream, String.class);
		System.out.println(val);
	}

	@Test
	public void testDocSizeLimit() {
		String json = "{\"a\":1,\"b\":2}";
		Json.builder().docLimit(13).build().fromString(json);
		Assert.assertThrows(ModelException.class, () -> {
			Json.builder().docLimit(12).build().fromString(json);
		});
	}
}
