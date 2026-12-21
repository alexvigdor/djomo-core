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
package com.bigcloud.djomo.io;

import java.io.FilterReader;
import java.io.IOException;
import java.io.Reader;

/**
 * A {@link java.io.FilterReader} enforcing a maximum document size, throwing
 * {@link java.io.IOException} once the limit is exceeded.  Used by
 * {@link com.bigcloud.djomo.json.JsonParser} to enforce the document limit
 * configured in {@link com.bigcloud.djomo.api.config.JsonParserConfig}.
 */
public class DocLimitingReader extends FilterReader {
	final long limit;
	long remaining;

	public DocLimitingReader(Reader in, long limit) {
		super(in);
		this.limit = limit;
		remaining = limit;
	}

	@Override
	public int read(char[] buf, int pos, int len) throws IOException {
		int read = in.read(buf, pos, len);
		checkDocLength(remaining -= read);
		return read;
	}

	@Override
	public int read() throws IOException {
		int read = in.read();
		if (read >= 0) {
			checkDocLength(--remaining);
		}
		return read;
	}

	@Override
	public long skip(long numChars) throws IOException {
		long skipped = in.skip(numChars);
		checkDocLength(remaining -= skipped);
		return skipped;
	}

	private void checkDocLength(long remaining) throws IOException {
		if (remaining < 0) {
			throw new IOException("Document exceeds maximum length of " + limit + " characters.");
		}
	}
}
