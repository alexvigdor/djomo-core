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
package com.bigcloud.djomo.object;

import java.util.HexFormat;

/**
 * A BeanFieldName is a special form of char sequence that carries pre-baked
 * quoted, escaped field names with trailing colons, to optimize serialization
 * 
 * @author Alex Vigdor
 *
 */
public class BeanFieldName implements CharSequence {
	final String str;
	final String compactFieldStr;
	final String spacedFieldStr;
	final int len;

	private BeanFieldName(String source, String escaped) {
		str = source;
		len = source.length();
		compactFieldStr = "\"" + escaped + "\":";
		spacedFieldStr = "\"" + escaped + "\" : ";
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
		String subSeq = str.substring(start, end);
		return new BeanFieldName(subSeq, escape(subSeq).toString());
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
		if (o instanceof BeanFieldName s) {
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

	private static StringBuilder escape(CharSequence source) {
		int len = source.length();
		HexFormat HEX = HexFormat.of();
		StringBuilder sb = new StringBuilder(len + 8);
		for (int i = 0; i < len; i++) {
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
		return sb;
	}

	public static CharSequence fieldNameFor(String source) {
		int len = source.length();
		if (len > 2048) {
			return source;
		}
		for (int i = 0; i < len; i++) {
			char c = source.charAt(i);
			if (c == '\\' || c == '"' || c < 32) {
				StringBuilder sb = escape(source);
				return sb.length() < 2048 ? new BeanFieldName(source, sb.toString()) : source;
			}
		}
		return new BeanFieldName(source, source); // Fast path: zero allocations if nothing to escape
	}

	public String getCompactField() {
		return compactFieldStr;
	}

	public String getSpacedField() {
		return spacedFieldStr;
	}
}
