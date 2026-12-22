/*******************************************************************************
 * Copyright 2022 Alex Vigdor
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

import java.io.IOException;
import java.io.Writer;

/**
 * {@link CharSink} adapter forwarding buffered characters to a
 * {@link java.io.Writer}, wrapping {@link java.io.IOException} in unchecked
 * exceptions.  Closing the sink closes the underlying writer.
 */
public class WriterSink implements CharSink {
	final Writer writer;
	char[] buffer;

	public WriterSink(Writer writer) {
		this.writer = writer;
	}

	@Override
	public void buffer(char[] buffer) {
		this.buffer = buffer;
	}

	@Override
	public void next(int len) {
		try {
			writer.write(buffer, 0, len);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	public void last(int len) {
		try {
			writer.write(buffer, 0, len);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	public void close() {
		try {
			writer.close();
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

}
