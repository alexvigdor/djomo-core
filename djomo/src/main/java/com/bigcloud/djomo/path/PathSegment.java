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
 * A single segment of a JSONPath query (RFC 9535): a child segment
 * ( {@code .name}, {@code .*}, {@code [selector,…]} ) or a descendant
 * segment ( {@code ..name}, {@code ..*}, {@code ..[selector,…]} ), holding
 * one or more selectors.
 * 
 * @author Alex Vigdor
 *
 */
public final class PathSegment {

	/**
	 * The kind of segment.
	 */
	public enum Kind {
		/**
		 * A child segment, drilling down one level.
		 */
		CHILD,
		/**
		 * A descendant segment, drilling down one or more levels.
		 */
		DESCENDANT
	}

	private final Kind kind;
	private final Selector[] selectors;

	public PathSegment(Kind kind, Selector[] selectors) {
		this.kind = kind;
		this.selectors = selectors;
	}

	/**
	 * @return whether this is a child segment or a descendant segment
	 */
	public Kind kind() {
		return kind;
	}

	/**
	 * @return the selectors of this segment, in query order
	 */
	public Selector[] selectors() {
		return selectors;
	}

	/**
	 * Render the canonical form of this segment: the member-name shorthand
	 * where the standard allows it, otherwise bracketed selection. A
	 * bracketed child segment is not preceded by a dot per the standard's
	 * child-segment production; a descendant segment is always preceded by a
	 * double dot.
	 */
	@Override
	public String toString() {
		if (selectors.length == 1 && selectors[0] instanceof Selector.NameSelector name
				&& isMemberNameShorthand(name.name())) {
			return (kind == Kind.DESCENDANT ? ".." : ".") + name.name();
		}
		StringBuilder sb = new StringBuilder();
		if (kind == Kind.DESCENDANT) {
			sb.append("..");
		}
		sb.append('[');
		for (int i = 0; i < selectors.length; i++) {
			if (i > 0) {
				sb.append(", ");
			}
			sb.append(selectors[i]);
		}
		return sb.append(']').toString();
	}

	private static boolean isMemberNameShorthand(String name) {
		if (name.isEmpty()) {
			return false;
		}
		if (!isNameFirst(name.codePointAt(0))) {
			return false;
		}
		for (int i = 0; i < name.length();) {
			int cp = name.codePointAt(i);
			if (!isNameChar(cp)) {
				return false;
			}
			i += Character.charCount(cp);
		}
		return true;
	}

	static boolean isNameFirst(int codePoint) {
		return (codePoint >= 0x41 && codePoint <= 0x5A) || (codePoint >= 0x61 && codePoint <= 0x7A) || codePoint == '_'
				|| (codePoint >= 0x80 && codePoint <= 0xD7FF) || codePoint >= 0xE000;
	}

	static boolean isNameChar(int codePoint) {
		return isNameFirst(codePoint) || (codePoint >= 0x30 && codePoint <= 0x39);
	}

}
