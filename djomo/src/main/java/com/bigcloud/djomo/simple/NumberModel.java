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
package com.bigcloud.djomo.simple;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;

import com.bigcloud.djomo.api.ModelContext;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.Visitor;
import com.bigcloud.djomo.base.BaseModel;
import com.bigcloud.djomo.internal.CharArraySequence;
import com.bigcloud.djomo.internal.FloatingParser;

/**
 * Base model for numeric wrapper types, handling parsing and conversion of JSON
 * numbers.
 */
public class NumberModel<N extends Number> extends BaseModel<N> {

	/**
	 * Maximum length, in characters, of a floating point token that is parsed as
	 * a double.  Tokens longer than this threshold are parsed as {@link
	 * BigDecimal} to preserve their exact decimal value.
	 * <p>
	 * A double holds at most 17 significant decimal digits, so any floating point
	 * token carrying more precision than that is rounded to the nearest
	 * representable double when parsed as a double.  That rounding is the greatest
	 * fidelity a double can provide: the parsed value is the correctly rounded
	 * nearest double, identical to what {@link Double#parseDouble(String)} and
	 * {@link BigDecimal#doubleValue()} produce.  Preserving the exact decimal
	 * value of high-precision tokens requires a {@link BigDecimal}, which is what
	 * happens above this threshold and whenever a value overflows or underflows a
	 * double (see {@link #parseFloatingChars}).
	 */
	private static final int MAX_DOUBLE_DIGITS = 40;

	private static final String INFINITY = "Infinity";

	private static final BigInteger INT_MIN = BigInteger.valueOf(Integer.MIN_VALUE);
	private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);
	private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
	private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

	public NumberModel(Type type, ModelContext context) {
		super(type, context);
	}

	@Override
	public N convert(Object o) {
		if (o == null) {
			return null;
		}
		if (o.getClass() == getType()) {
			return (N) o;
		}
		if (o instanceof Number) {
			return convertNumber((Number) o);
		}
		return parse(getParseable(o));
	}

	public N parse(String str) {
		return (N) Double.valueOf(str);
	}

	protected N convertNumber(Number value) {
		return (N) value;
	}

	@Override
	public void visit(N obj, Visitor visitor) {
		var nm = models.get((Class) obj.getClass());
		if(nm != this) {
			nm.visit(obj, visitor);
		}
		else {
			visitor.visitDouble(obj.doubleValue());
		}
	}

	/**
	 * <p>
	 * Parse a numeric token, selecting the simplest {@link Number} representation
	 * that holds the value without loss of precision.  The token is read as a
	 * {@link CharSequence} and scanned for non-numeric characters:
	 * </p>
	 * <ul>
	 * <li>If the token contains only integer digits, it is parsed exactly as an
	 * int, a long, or, when the value is too large for a long, a
	 * {@link BigInteger}.</li>
	 * <li>If the token contains other characters (decimal point, exponent,
	 * NaN, Infinity), it is parsed as the nearest representable double; tokens
	 * longer than {@link #MAX_DOUBLE_DIGITS} characters, or whose value
	 * overflows or underflows a double, are parsed as a {@link BigDecimal} to
	 * preserve the exact value.</li>
	 * </ul>
	 */
	@Override
	public N parse(Parser parser) {
		CharSequence seq = parser.parseString();
		if (seq == null) {
			return null;
		}
		Number result;
		if (seq instanceof CharArraySequence cas) {
			// fast path: operate directly against the backing char[]
			result = parseChars(cas.buffer, cas.start, cas.len);
		} else {
			result = parseSequence(seq);
		}
		return (N) result;
	}

	/**
	 * Fast path parsing directly against the char[] that backs a
	 * CharArraySequence, avoiding charAt dispatch and any intermediate String
	 * or char[] copies.
	 */
	private static Number parseChars(char[] buf, int start, int len) {
		if (len == 0) {
			throw new NumberFormatException("Empty numeric token");
		}
		int end = start + len;
		int p = start;
		boolean negative = false;
		char c = buf[p];
		if (c == '-' || c == '+') {
			negative = c == '-';
			p++;
		}
		if (p == end) {
			throw new NumberFormatException("Malformed numeric token");
		}
		// classify: an integer token consists solely of ASCII digits
		int i = p;
		while (i < end) {
			char d = buf[i];
			if (d < '0' || d > '9') {
				break;
			}
			i++;
		}
		if (i == end) {
			return parseIntegerChars(buf, p, end, negative);
		}
		return parseFloatingChars(buf, start, end);
	}

	/**
	 * Parse a token of only integer digits exactly, down converting to the
	 * simplest representation that holds the value.
	 */
	private static Number parseIntegerChars(char[] buf, int start, int end, boolean negative) {
		// skip leading zeros, leaving at least one digit
		int p = start;
		while (p + 1 < end && buf[p] == '0') {
			p++;
		}
		if (end - p <= 18) {
			// no more than 18 significant digits cannot overflow a long
			long val = 0;
			for (int i = p; i < end; i++) {
				val = val * 10 + buf[i] - '0';
			}
			if (negative) {
				val = -val;
			}
			return smallestInteger(val);
		}
		BigInteger bi = accumulateChars(buf, p, end);
		if (negative) {
			bi = bi.negate();
		}
		return smallestNumber(bi);
	}

	/**
	 * Accumulate a sequence of ASCII digits into a BigInteger, processing up to
	 * 18 digits at a time as longs to minimize BigInteger operations.
	 */
	private static BigInteger accumulateChars(char[] buf, int start, int end) {
		BigInteger result = null;
		int i = start;
		while (i < end) {
			int chunkEnd = Math.min(i + 18, end);
			long chunk = 0;
			for (int j = i; j < chunkEnd; j++) {
				chunk = chunk * 10 + buf[j] - '0';
			}
			if (result == null) {
				result = BigInteger.valueOf(chunk);
			} else {
				result = result.multiply(BigInteger.TEN.pow(chunkEnd - i)).add(BigInteger.valueOf(chunk));
			}
			i = chunkEnd;
		}
		return result;
	}

	/**
	 * Parse a token containing non-integer characters (decimal point, exponent,
	 * NaN, Infinity, or other content) as precisely as a double can represent it:
	 * the correctly rounded nearest double.  Tokens longer than {@link
	 * #MAX_DOUBLE_DIGITS} characters, or whose value underflows or overflows a
	 * double, are parsed as {@link BigDecimal} to preserve the exact value.
	 */
	private static Number parseFloatingChars(char[] buf, int start, int end) {
		int len = end - start;
		if (len > MAX_DOUBLE_DIGITS) {
			// the token cannot be held distinctly in a double; preserve it exactly
			return new BigDecimal(buf, start, len);
		}
		double val = FloatingParser.parseNumber(buf, start, len);
		if (val == 0 && len > 1 || Double.isInfinite(val) && !isInfinityLiteral(buf, start, end)) {
			// exponent underflow or overflow; preserve the exact value
			return new BigDecimal(buf, start, len);
		}
		return Double.valueOf(val);
	}

	/**
	 * Whether the token is the literal "Infinity" or "-Infinity", which {@link
	 * FloatingParser} parses to an infinite value without overflow.
	 */
	private static boolean isInfinityLiteral(char[] buf, int start, int end) {
		int len = end - start;
		int i = start;
		if (len == INFINITY.length() + 1) {
			if (buf[start] != '-') {
				return false;
			}
			i = start + 1;
			len = INFINITY.length();
		} else if (len != INFINITY.length()) {
			return false;
		}
		for (int j = 0; j < len; j++) {
			if (buf[i + j] != INFINITY.charAt(j)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Generic path for arbitrary {@link CharSequence} tokens, operating through
	 * charAt.  Mirrors {@link #parseChars(char[], int, int)}.
	 */
	private static Number parseSequence(CharSequence seq) {
		int len = seq.length();
		if (len == 0) {
			throw new NumberFormatException("Empty numeric token");
		}
		int p = 0;
		boolean negative = false;
		char c = seq.charAt(p);
		if (c == '-' || c == '+') {
			negative = c == '-';
			p++;
		}
		if (p == len) {
			throw new NumberFormatException("Malformed numeric token");
		}
		// classify: an integer token consists solely of ASCII digits
		int i = p;
		while (i < len) {
			char d = seq.charAt(i);
			if (d < '0' || d > '9') {
				break;
			}
			i++;
		}
		if (i == len) {
			return parseIntegerSequence(seq, p, len, negative);
		}
		return parseFloatingSequence(seq);
	}

	private static Number parseIntegerSequence(CharSequence seq, int start, int end, boolean negative) {
		// skip leading zeros, leaving at least one digit
		int p = start;
		while (p + 1 < end && seq.charAt(p) == '0') {
			p++;
		}
		if (end - p <= 18) {
			// no more than 18 significant digits cannot overflow a long
			long val = 0;
			for (int i = p; i < end; i++) {
				val = val * 10 + seq.charAt(i) - '0';
			}
			if (negative) {
				val = -val;
			}
			return smallestInteger(val);
		}
		BigInteger bi = accumulateSequence(seq, p, end);
		if (negative) {
			bi = bi.negate();
		}
		return smallestNumber(bi);
	}

	private static BigInteger accumulateSequence(CharSequence seq, int start, int end) {
		BigInteger result = null;
		int i = start;
		while (i < end) {
			int chunkEnd = Math.min(i + 18, end);
			long chunk = 0;
			for (int j = i; j < chunkEnd; j++) {
				chunk = chunk * 10 + seq.charAt(j) - '0';
			}
			if (result == null) {
				result = BigInteger.valueOf(chunk);
			} else {
				result = result.multiply(BigInteger.TEN.pow(chunkEnd - i)).add(BigInteger.valueOf(chunk));
			}
			i = chunkEnd;
		}
		return result;
	}

	/**
	 * Generic path for arbitrary {@link CharSequence} tokens.  Materializes the
	 * token and delegates to {@link #parseFloatingChars} so that both paths apply
	 * identical parsing.  The string and char[] allocation only occurs when a
	 * filter converts tokens away from {@link CharArraySequence}.
	 */
	private static Number parseFloatingSequence(CharSequence seq) {
		char[] chars = seq.toString().toCharArray();
		return parseFloatingChars(chars, 0, chars.length);
	}

	/**
	 * Select the simplest integer representation that holds the value.
	 */
	private static Number smallestInteger(long val) {
		if (val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE) {
			return Integer.valueOf((int) val);
		}
		return Long.valueOf(val);
	}

	/**
	 * Select the simplest numeric representation that holds the value.
	 */
	private static Number smallestNumber(BigInteger bi) {
		if (bi.compareTo(INT_MIN) >= 0 && bi.compareTo(INT_MAX) <= 0) {
			return Integer.valueOf(bi.intValue());
		}
		if (bi.compareTo(LONG_MIN) >= 0 && bi.compareTo(LONG_MAX) <= 0) {
			return Long.valueOf(bi.longValue());
		}
		return bi;
	}

}