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
package com.bigcloud.djomo.api;

/**
 * Callback sink receiving character output buffers from a JSON writer.  The
 * writer fills a shared buffer and calls {@link #next(int)} to consume the
 * specified number of characters from the most recently buffered array.  The
 * appropriate idiom is {@code next()} followed by {@link #close()}: the
 * writer's close() emits its remaining buffered characters with a final
 * {@code next()}, then calls {@code close()}, so sinks that wrap a closeable
 * output resource should close it there.
 */
public interface CharSink extends AutoCloseable {
	void buffer(char[] buffer);
	// sink should consume len chars from buffer
	void next(int len);
	@Override
	default void close() {
	}
}