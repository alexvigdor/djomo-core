/*******************************************************************************
 * Copyright 2025 Alex Vigdor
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

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

import org.testng.annotations.Test;

import com.bigcloud.djomo.Json;
import com.bigcloud.djomo.error.ModelException;

public class BufferOverflowTest {
	@Test(expectedExceptions = ModelException.class)
	public void endlessStringTest() throws IOException {
		InputStream endlessStringStream = new InputStream() {
			boolean first = true;

			@Override
			public int read() throws IOException {
				if (first) {
					first = false;
					return '"';
				}
				return 'a';
			}

		};
		Json json = new Json();
		json.read(endlessStringStream);
	}

	@Test(expectedExceptions = ModelException.class)
	public void endlessControlCharStreamTest() throws IOException {
		// a stream of endless control characters never delivers a token; hasValue
		// must give up after SEEK_LIMIT skipped characters rather than spin forever
		InputStream endlessControlChars = new InputStream() {
			@Override
			public int read() throws IOException {
				return 1;
			}
		};
		Json json = new Json();
		try (var stream = json.readStream(endlessControlChars, Map.class)) {
			stream.toList();
		}
	}
}
