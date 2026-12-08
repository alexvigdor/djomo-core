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

import java.util.ArrayList;
import java.util.List;

/**
 * A hand-rolled recursive descent parser for the subset of the RFC 9535
 * JSONPath grammar (Appendix A, Figure 2) supported by djomo:
 * 
 * <pre>
 * jsonpath-query      = root-identifier segments
 * segments            = *(S segment)
 * segment             = child-segment / descendant-segment
 * child-segment       = "[" S selector *(S "," S selector) S "]"
 *                     / "." (wildcard-selector / member-name-shorthand)
 * descendant-segment  = ".." ("[" S selector *(S "," S selector) S "]"
 *                        / wildcard-selector / member-name-shorthand)
 * selector            = name-selector / wildcard-selector / slice-selector / index-selector
 * </pre>
 * 
 * <p>
 * Filter selectors ( {@code [?…]} ), function expressions, and negative
 * indices or slice parameters are not in the supported subset and cause a
 * {@link PathException} to be thrown, failing fast at configuration time.
 * </p>
 * 
 * @author Alex Vigdor
 *
 */
final class PathQueryParser {
	private final CharSequence path;
	private final int length;
	private int pos;

	PathQueryParser(CharSequence path) {
		this.path = path;
		this.length = path.length();
	}

	PathQuery parse() {
		if (length == 0 || path.charAt(0) != '$') {
			throw new PathException(path, 0, "expected root identifier '$'");
		}
		pos = 1;
		List<PathSegment> segments = new ArrayList<>();
		while (true) {
			skipS();
			if (pos >= length) {
				break;
			}
			char c = path.charAt(pos);
			if (c == '.') {
				boolean descendant = pos + 1 < length && path.charAt(pos + 1) == '.';
				pos += descendant ? 2 : 1;
				segments.add(parseSegmentTail(descendant));
			} else if (c == '[') {
				segments.add(parseChildSegment());
			} else {
				throw new PathException(path, pos, "expected segment, found '" + c + "'");
			}
		}
		if (segments.size() > PathQuery.MAX_SEGMENTS) {
			throw new PathException(path, pos, "too many segments (max " + PathQuery.MAX_SEGMENTS + ")");
		}
		return new PathQuery(segments.toArray(new PathSegment[0]));
	}

	private PathSegment parseSegmentTail(boolean descendant) {
		skipS();
		if (pos >= length) {
			throw new PathException(path, pos, "expected name, wildcard or selector after dot");
		}
		char c = path.charAt(pos);
		if (c == '[') {
			if (!descendant) {
				// a bracketed child segment is not preceded by a dot per the
				// standard's child-segment production; '..[...]' is fine
				throw new PathException(path, pos - 1,
						"bracketed selection must not follow '.' (use it without the dot)");
			}
			pos++;
			return new PathSegment(PathSegment.Kind.DESCENDANT, parseBracketContents());
		}
		if (c == '*') {
			pos++;
			return new PathSegment(descendant ? PathSegment.Kind.DESCENDANT : PathSegment.Kind.CHILD,
					new Selector[] { Selector.WildcardSelector.INSTANCE });
		}
		int cp = codePointAt(pos);
		if (!PathSegment.isNameFirst(cp)) {
			throw new PathException(path, pos, "expected member name, wildcard or '[' after dot, found '" + c + "'");
		}
		String name = parseNameShorthand();
		return new PathSegment(descendant ? PathSegment.Kind.DESCENDANT : PathSegment.Kind.CHILD,
				new Selector[] { new Selector.NameSelector(name) });
	}

	private PathSegment parseChildSegment() {
		// pos is at '['
		pos++;
		Selector[] selectors = parseBracketContents();
		return new PathSegment(PathSegment.Kind.CHILD, selectors);
	}

	/**
	 * Parse the contents of a bracketed selection; pos is just past the '['.
	 */
	private Selector[] parseBracketContents() {
		List<Selector> selectors = new ArrayList<>();
		while (true) {
			skipS();
			Selector selector = parseSelector();
			selectors.add(selector);
			skipS();
			if (pos >= length) {
				throw new PathException(path, pos, "unterminated bracketed selection, expected ']'");
			}
			char c = path.charAt(pos);
			if (c == ',') {
				pos++;
				continue;
			}
			if (c == ']') {
				pos++;
				break;
			}
			throw new PathException(path, pos, "expected ',' or ']' in bracketed selection, found '" + c + "'");
		}
		return selectors.toArray(new Selector[0]);
	}

	/**
	 * Parse a single selector, without surrounding brackets.
	 */
	private Selector parseSelector() {
		skipS();
		if (pos >= length) {
			throw new PathException(path, pos, "expected selector, found end of path");
		}
		char c = path.charAt(pos);
		if (c == '*') {
			pos++;
			return Selector.WildcardSelector.INSTANCE;
		}
		if (c == '"' || c == '\'') {
			return new Selector.NameSelector(parseStringLiteral(c));
		}
		if (c == '?') {
			throw new PathException(path, pos, "filter expressions are not supported");
		}
		if (c == ':') {
			// slice with omitted start
			return parseSlice(null);
		}
		if (c == '-' || (c >= '0' && c <= '9')) {
			int start = parseIntValue();
			skipS();
			if (pos < length && path.charAt(pos) == ':') {
				return parseSlice(start);
			}
			if (start < 0) {
				throw new PathException(path, pos, "negative indices are not supported");
			}
			return new Selector.IndexSelector(start);
		}
		throw new PathException(path, pos, "expected selector, found '" + c + "'");
	}

	/**
	 * Parse the remainder of a slice selector after an optional start
	 * integer; pos is just past the first ':'.
	 */
	private Selector parseSlice(Integer start) {
		if (start != null && start < 0) {
			throw new PathException(path, pos, "negative slice parameters are not supported");
		}
		pos++;
		skipS();
		Integer end = null;
		if (pos < length) {
			char c = path.charAt(pos);
			if (c == '-' || (c >= '0' && c <= '9')) {
				end = parseIntValue();
				if (end < 0) {
					throw new PathException(path, pos, "negative slice parameters are not supported");
				}
			}
		}
		int step = 1;
		skipS();
		if (pos < length && path.charAt(pos) == ':') {
			pos++;
			skipS();
			if (pos < length) {
				char c = path.charAt(pos);
				if (c == '-' || (c >= '0' && c <= '9')) {
					step = parseIntValue();
					if (step < 0) {
						throw new PathException(path, pos, "negative slice parameters are not supported");
					}
				}
			}
		}
		skipS();
		if (pos >= length || path.charAt(pos) != ']') {
			throw new PathException(path, pos, "expected ']' after slice selector, found '"
					+ (pos < length ? path.charAt(pos) : "end of path") + "'");
		}
		// leave pos at the ']'; the bracketed selection loop consumes it
		return new Selector.SliceSelector(start, end, step);
	}

	/**
	 * Parse a decimal integer per the standard's {@code int} production
	 * (no leading zeros), rejecting values that do not fit a Java int.
	 */
	private int parseIntValue() {
		int start = pos;
		boolean negative = false;
		if (pos < length && path.charAt(pos) == '-') {
			negative = true;
			pos++;
		}
		if (pos >= length) {
			throw new PathException(path, start, "expected integer, found end of path");
		}
		char c = path.charAt(pos);
		if (c == '0') {
			pos++;
			if (pos < length && path.charAt(pos) >= '0' && path.charAt(pos) <= '9') {
				throw new PathException(path, pos, "integers must not have leading zeros");
			}
			return negative ? 0 : 0;
		}
		if (c < '1' || c > '9') {
			throw new PathException(path, pos, "expected integer, found '" + c + "'");
		}
		long value = 0;
		while (pos < length) {
			char d = path.charAt(pos);
			if (d < '0' || d > '9') {
				break;
			}
			pos++;
			value = value * 10 + d - '0';
			if (value > Integer.MAX_VALUE) {
				throw new PathException(path, pos, "integer out of range");
			}
		}
		return negative ? (int) -value : (int) value;
	}

	/**
	 * Parse a string literal with the standard's quote and escape rules;
	 * pos is at the opening quote.
	 */
	private String parseStringLiteral(char quote) {
		pos++;
		StringBuilder sb = new StringBuilder(16);
		char other = quote == '"' ? '\'' : '"';
		while (true) {
			if (pos >= length) {
				throw new PathException(path, pos, "unterminated string literal");
			}
			char c = path.charAt(pos);
			if (c == quote) {
				pos++;
				break;
			}
			if (c == other) {
				sb.append(c);
				pos++;
				continue;
			}
			if (c == '\\') {
				pos++;
				parseEscape(sb, quote);
				continue;
			}
			int cp;
			if (Character.isHighSurrogate(c)) {
				if (pos + 1 < length && Character.isLowSurrogate(path.charAt(pos + 1))) {
					pos += 2;
					cp = Character.toCodePoint(c, path.charAt(pos - 1));
				} else {
					throw new PathException(path, pos, "lone surrogate in string literal");
				}
			} else if (Character.isLowSurrogate(c)) {
				throw new PathException(path, pos, "lone surrogate in string literal");
			} else {
				pos++;
				cp = c;
			}
			if (cp < 0x20) {
				throw new PathException(path, pos, "control characters must be escaped in string literals");
			}
			sb.appendCodePoint(cp);
		}
		return sb.toString();
	}

	/**
	 * Parse an escape sequence; pos is just past the backslash.
	 */
	private void parseEscape(StringBuilder sb, char quote) {
		if (pos >= length) {
			throw new PathException(path, pos, "unterminated escape sequence");
		}
		char c = path.charAt(pos++);
		switch (c) {
		case 'b' -> sb.append('\b');
		case 'f' -> sb.append('\f');
		case 'n' -> sb.append('\n');
		case 'r' -> sb.append('\r');
		case 't' -> sb.append('\t');
		case '/' -> sb.append('/');
		case '\\' -> sb.append('\\');
		case '\'' -> {
			if (quote == '\'') {
				sb.append('\'');
			} else {
				throw new PathException(path, pos - 1, "invalid escape in double-quoted string");
			}
		}
		case '"' -> {
			if (quote == '"') {
				sb.append('"');
			} else {
				throw new PathException(path, pos - 1, "invalid escape in single-quoted string");
			}
		}
		case 'u' -> {
			// a 16-bit unit; surrogate tests use the char-based methods
			char cp = (char) parseHex16();
			if (Character.isHighSurrogate(cp)) {
				if (pos + 1 < length && path.charAt(pos) == '\\' && path.charAt(pos + 1) == 'u') {
					pos += 2;
					char low = (char) parseHex16();
					if (!Character.isLowSurrogate(low)) {
						throw new PathException(path, pos, "expected low surrogate after high surrogate");
					}
					sb.appendCodePoint(Character.toCodePoint(cp, low));
				} else {
					throw new PathException(path, pos, "expected low surrogate after high surrogate");
				}
			} else if (Character.isLowSurrogate(cp)) {
				throw new PathException(path, pos, "lone surrogate escape in string literal");
			} else {
				sb.appendCodePoint(cp);
			}
		}
		default -> throw new PathException(path, pos - 1, "invalid escape character '" + c + "'");
		}
	}

	/**
	 * Parse exactly four hex digits, i.e. the digits of a Unicode escape
	 * sequence; pos advances past them.
	 */
	private int parseHex16() {
		if (pos + 4 > length) {
			throw new PathException(path, pos, "expected 4 hex digits");
		}
		int value = 0;
		for (int i = 0; i < 4; i++) {
			char c = path.charAt(pos++);
			int digit;
			if (c >= '0' && c <= '9') {
				digit = c - '0';
			} else if (c >= 'a' && c <= 'f') {
				digit = c - 'a' + 10;
			} else if (c >= 'A' && c <= 'F') {
				digit = c - 'A' + 10;
			} else {
				throw new PathException(path, pos - 1, "expected hex digit, found '" + c + "'");
			}
			value = (value << 4) | digit;
		}
		return value;
	}

	/**
	 * Parse a member-name shorthand, i.e. an unquoted name per the standard's
	 * {@code name-first *name-char} production; pos is at the name-first
	 * character.
	 */
	private String parseNameShorthand() {
		StringBuilder sb = new StringBuilder(16);
		int first = codePointAt(pos);
		advanceCodePoint(first);
		sb.appendCodePoint(first);
		while (pos < length) {
			int cp = codePointAt(pos);
			if (!PathSegment.isNameChar(cp)) {
				break;
			}
			advanceCodePoint(cp);
			sb.appendCodePoint(cp);
		}
		return sb.toString();
	}

	/**
	 * Read the code point at pos, rejecting lone surrogates.
	 */
	private int codePointAt(int p) {
		char c = path.charAt(p);
		if (Character.isHighSurrogate(c)) {
			if (p + 1 < length && Character.isLowSurrogate(path.charAt(p + 1))) {
				return Character.toCodePoint(c, path.charAt(p + 1));
			}
			throw new PathException(path, p, "lone surrogate");
		}
		return c;
	}

	private void advanceCodePoint(int cp) {
		pos += Character.charCount(cp);
	}

	/**
	 * Skip optional whitespace (space, tab, CR, LF) per the standard's S
	 * production.
	 */
	private void skipS() {
		while (pos < length) {
			char c = path.charAt(pos);
			if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
				pos++;
			} else {
				break;
			}
		}
	}

}
