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
 * A single selector from a JSONPath query (RFC 9535), per the subset of the
 * standard supported by djomo: name, wildcard, index and (forward) slice
 * selectors.
 * 
 * <p>
 * Filter selectors ( {@code [?…]} ), negative indices and function
 * expressions are not supported and are rejected at parse time.
 * </p>
 * 
 * @author Alex Vigdor
 *
 */
public sealed interface Selector permits Selector.NameSelector, Selector.WildcardSelector, Selector.IndexSelector,
		Selector.SliceSelector {

	/**
	 * Test whether this selector selects the given path element.
	 * 
	 * <p>
	 * A selector may only select elements of a matching kind: name selectors
	 * select object members ( {@link FieldElement} ) and index/slice selectors
	 * select array items ( {@link ListElement} ). A wildcard selector selects
	 * the nodes of all children of an object or array, per the standard.
	 * </p>
	 * 
	 * @param element the path element to test
	 * @return true if this selector selects the element
	 */
	boolean selects(PathElement element);

	/**
	 * A name selector, selecting an object member with a matching name.
	 * Names are compared by exact Unicode identity.
	 */
	record NameSelector(String name) implements Selector {
		@Override
		public boolean selects(PathElement element) {
			return element instanceof FieldElement field && name.equals(field.name);
		}

		@Override
		public String toString() {
			// note: there is no StringBuilder(char) constructor, so the opening
		// quote must be appended explicitly rather than used as a constructor
		// argument (a char argument silently selects the capacity overload)
		StringBuilder sb = new StringBuilder(name.length() + 2);
		sb.append('"');
			for (int i = 0; i < name.length();) {
				int cp = name.codePointAt(i);
				switch (cp) {
					case '\\' -> sb.append("\\\\");
					case '"' -> sb.append("\\\"");
					case '\b' -> sb.append("\\b");
					case '\f' -> sb.append("\\f");
					case '\n' -> sb.append("\\n");
					case '\r' -> sb.append("\\r");
					case '\t' -> sb.append("\\t");
					default -> {
						if (cp < 0x20) {
							sb.append(String.format("\\u%04x", cp));
						} else {
							sb.appendCodePoint(cp);
						}
					}
				}
				i += Character.charCount(cp);
			}
			return sb.append('"').toString();
		}
	}

	/**
	 * A wildcard selector, selecting all children of an object or all items of
	 * an array.
	 */
	record WildcardSelector() implements Selector {
		public static final WildcardSelector INSTANCE = new WildcardSelector();

		@Override
		public boolean selects(PathElement element) {
			return element instanceof FieldElement || element instanceof ListElement;
		}

		@Override
		public String toString() {
			return "*";
		}
	}

	/**
	 * An index selector, selecting a single array item by its non-negative
	 * zero-based index.
	 */
	record IndexSelector(int index) implements Selector {
		@Override
		public boolean selects(PathElement element) {
			return element instanceof ListElement list && list.index == index;
		}

		@Override
		public String toString() {
			return Integer.toString(index);
		}
	}

	/**
	 * A forward array slice selector, {@code [start : end : step]}, selecting
	 * array items with {@code start <= index < end} stepping by {@code step}.
	 * 
	 * <p>
	 * Omitted parameters are represented with {@code null} for start and end
	 * (defaulting to {@code 0} and unbounded) and {@code 1} for an omitted
	 * step. All provided parameters must be non-negative, which makes
	 * membership decidable without knowing the array length, so the selector
	 * can be evaluated in a single forward pass. A step of zero is valid per
	 * the standard but selects no items.
	 * </p>
	 */
	record SliceSelector(Integer start, Integer end, int step) implements Selector {
		@Override
		public boolean selects(PathElement element) {
			if (element instanceof ListElement list && step > 0) {
				int index = list.index;
				int s = start == null ? 0 : start;
				return index >= s && (end == null || index < end) && (index - s) % step == 0;
			}
			return false;
		}

		@Override
		public String toString() {
			StringBuilder sb = new StringBuilder();
			if (start != null) {
				sb.append(start);
			}
			sb.append(':');
			if (end != null) {
				sb.append(end);
			}
			if (step != 1) {
				sb.append(':').append(step);
			}
			return sb.toString();
		}
	}

}
