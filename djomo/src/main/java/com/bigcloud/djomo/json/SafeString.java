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
package com.bigcloud.djomo.json;

import java.util.HexFormat;

/**
 * Represents a json-safe char sequence that does not require escaping, for
 * internal djomo use
 * 
 * @author Alex Vigdor
 *
 */
public class SafeString implements SafeCharSequence {
	final String str;
	final int len;

	private SafeString(String source) {
		str = source;
		len = source.length();
	}

	@Override
	public int length() {
		return len;
	}

	@Override
	public char charAt(int index) {
		return str.charAt(index);
	}

	@Override
	public CharSequence subSequence(int start, int end) {
		return new SafeString(str.substring(start, end));
	}

	@Override
	public String toString() {
		return str;
	}

	@Override
	public int hashCode() {
		return str.hashCode();
	}

	@Override
	public boolean equals(Object o) {
		if (o instanceof String s) {
			return str.equals(s);
		}
		if (o instanceof SafeString s) {
			return str.equals(s.str);
		}
		if (o instanceof CharSequence s) {
			if (len != s.length()) {
				return false;
			}
			for (int i = 0; i < len; i++) {
				if (str.charAt(i) != s.charAt(i)) {
					return false;
				}
			}
			return true;
		}
		return false;
	}

	@Override
	public int getChars(
			char[] dst,
			int dstBegin) {
		int l = len;
		str.getChars(0, l, dst, dstBegin);
		return dstBegin + l;
	}

	public static CharSequence safeStringFor(String source) {
		int len = source.length();
		if (len > 1024) {
			return source;
		}
		int first = -1;
		for (int i = 0; i < len; i++) {
			char c = source.charAt(i);
			if (c == '\\' || c == '"' || c < 32) {
				first = i;
				break;
			}
		}
		if (first == -1)
			return new SafeString(source); // Fast path: zero allocations if nothing to escape

		HexFormat HEX = HexFormat.of();
		StringBuilder sb = new StringBuilder(len + 8);
		sb.append(source, 0, first);
		for (int i = first; i < len; i++) {
			char c = source.charAt(i);
			if (c < 32) {
				String sub = switch (c) {
				case '\n' -> "\\n";
				case '\r' -> "\\r";
				case '\f' -> "\\f";
				case '\t' -> "\\t";
				case '\b' -> "\\b";
				default -> null;
				};
				if (sub != null) {
					sb.append(sub);
				} else {
					sb.append("\\u00");
					HEX.toHexDigits(sb, (byte) c);
				}
			} else {
				if (c == '\\' || c == '"') {
					sb.append('\\');
				}
				sb.append(c);
			}
		}
		if (sb.length() > 1024) {
			return source;
		}
		return new SafeString(sb.toString());
	}
}
