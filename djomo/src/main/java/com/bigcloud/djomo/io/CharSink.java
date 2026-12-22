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

/**
 * Callback sink receiving character output buffers from a JSON writer.  The
 * writer fills a shared buffer and calls {@link #next(int)} or
 * {@link #last(int)} to consume the specified number of characters from the
 * most recently buffered array.  The writer's close() calls {@link #close()}
 * after {@link #last(int)}, so sinks that wrap a closeable output resource
 * should close it there.
 */
public interface CharSink {
	void buffer(char[] buffer);
	// sink should consume len chars from buffer
	void next(int len);
	// sink should consume final len chars from buffer
	void last(int len);
	// sink should close its underlying output resource, if any; called by the
	// writer's close() after last()
	default void close() {
	}
}
