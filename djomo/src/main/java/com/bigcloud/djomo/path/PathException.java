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
package com.bigcloud.djomo.path;

/**
 * Thrown when a JSONPath query cannot be parsed.
 * 
 * <p>
 * Query patterns are parsed up-front (when a path filter is configured) and
 * this exception fails fast with the character offset of the first problem.
 * </p>
 * 
 * @author Alex Vigdor
 *
 */
public class PathException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final transient CharSequence path;
	private final transient int offset;

	public PathException(CharSequence path, int offset, String message) {
		super(message + " at offset " + offset + " of path \"" + path + "\"");
		this.path = path;
		this.offset = offset;
	}

	/**
	 * The query path that failed to parse.
	 * 
	 * @return the path
	 */
	public CharSequence getPath() {
		return path;
	}

	/**
	 * The character offset of the first character that could not be parsed.
	 * 
	 * @return the offset
	 */
	public int getOffset() {
		return offset;
	}

}
