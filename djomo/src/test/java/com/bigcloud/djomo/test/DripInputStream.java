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

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

public class DripInputStream extends FilterInputStream {
	final int bytes;

	protected DripInputStream(InputStream in, int bytes) {
		super(in);
		if(bytes < 1) {
			throw new IllegalArgumentException("bytes must be greater than zero");
		}
		this.bytes = bytes;
	}

	@Override
	public int read(byte[] buf, int off, int len) throws IOException {
		int take = len > bytes ? bytes : len;
		int took = -1;
		while (took < take) {
			int c = read();
			if (c == -1) {
				break;
			}
			if (took == -1) {
				took = 1;
			} else {
				++took;
			}
			buf[off++] = (byte) c;
		}
		return took;
	}
}
