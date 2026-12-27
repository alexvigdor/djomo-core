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
package com.bigcloud.djomo.json;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.temporal.TemporalAccessor;
import java.util.Arrays;
import java.util.UUID;

import com.bigcloud.djomo.Models;
import com.bigcloud.djomo.api.Field;
import com.bigcloud.djomo.api.ListModel;
import com.bigcloud.djomo.api.ObjectModel;
import com.bigcloud.djomo.api.Parser;
import com.bigcloud.djomo.api.ParserFilterFactory;
import com.bigcloud.djomo.api.TemporalType;
import com.bigcloud.djomo.api.config.JsonParserConfig;
import com.bigcloud.djomo.base.BaseParser;
import com.bigcloud.djomo.error.ModelException;
import com.bigcloud.djomo.internal.CharArraySequence;
import com.bigcloud.djomo.internal.CharBufferPool;
import com.bigcloud.djomo.internal.CharBufferPool.CharPair;
import com.bigcloud.djomo.internal.FloatingParser;
import com.bigcloud.djomo.io.DocLimitingReader;

/**
 * Streaming JSON parser reading JSON values (objects, arrays, or scalars)
 * from a {@link java.io.Reader}, applying the document size limit and the
 * configured {@link com.bigcloud.djomo.api.ParserFilter} chain.
 * <p>
 * Closing the parser closes the underlying reader, without reading further
 * than the last buffer refill.  With a bare parser, how many values to parse
 * is up to the owner; use {@link #hasValue()} to drive a loop and detect the
 * end of the stream.
 * </p>
 */
public class JsonParser extends BaseParser implements Parser, AutoCloseable {
	// Scale to 9 digits: index 0 (0 digits) to index 9 (9 digits)
	private static final int[] SCALE = { 0, 100_000_000, 10_000_000, 1_000_000, 100_000, 10_000, 1_000, 100, 10, 1 };

	/**
	 * Limit on how many consecutive non-token characters (whitespace or control
	 * characters) {@link #seekChar(char[], char)} and {@link #hasValue()} will skip
	 * before giving up and throwing a {@link ModelException}. A stream consisting
	 * only of non-token characters (for example, a maliciously endless input) would
	 * otherwise pin those methods forever.  This is a minimum boundary and may skew
	 * by a buffer length.
	 */
	private static final int SEEK_LIMIT = 10_000;

	private static final byte[] HEX_VAL = new byte[128];
	static {
		Arrays.fill(HEX_VAL, (byte) -1);
		for (int i = '0'; i <= '9'; i++)
			HEX_VAL[i] = (byte) (i - '0');
		for (int i = 'a'; i <= 'f'; i++)
			HEX_VAL[i] = (byte) (i - 'a' + 10);
		for (int i = 'A'; i <= 'F'; i++)
			HEX_VAL[i] = (byte) (i - 'A' + 10);
	}

	protected final CharPair buffers;
	final char[] input;
	final char[] overflow;
	protected final CharArraySequence charArraySequence;
	protected final Reader source;
	protected int readPosition;
	protected int inputLength;
	private boolean closed;

	public JsonParser(Models context, Reader source, JsonParserConfig config, ParserFilterFactory... filters) {
		super(context, config.mergeParserFilters(filters));
		this.source = config.getDocLimit() > 0 ? new DocLimitingReader(source, config.getDocLimit()) : source;
		buffers = CharBufferPool.acquire();
		input = buffers.io;
		overflow = buffers.scratch;
		charArraySequence = new CharArraySequence(input);
	}

	/**
	 * Return true if another JSON value is available in the stream, or false if
	 * the end of the stream has been reached.  Use this to drive a loop that
	 * parses multiple values sequentially from a single open parser; leading
	 * whitespace separators between values are skipped.  Throws a {@link
	 * ModelException} if the source provides only non-token characters without
	 * end.
	 */
	public boolean hasValue() {
		char[] buf = input;
		int rp = readPosition;
		int limit = SEEK_LIMIT;
		while (true) {
			int wp = inputLength;
			int i = rp;
			for (; i < wp; i++) {
				if (buf[i] > 32) {
					readPosition = i;
					return true;
				}
			}
			// no token in this buffer; account for the characters skipped
			if ((limit -= (i - rp)) < 0) {
				throw new ModelException("No token found after " + SEEK_LIMIT + " characters");
			}
			if (!refill()) {
				return false;
			}
			rp = 0;
		}
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			try {
				source.close();
			} catch (IOException e) {
				throw new ModelException("Error closing input source", e);
			} finally {
				CharBufferPool.release(buffers);
			}
		}
	}

	private boolean refill() {
		int len = 0;
		try {
			len = source.read(input, 0, CharBufferPool.IO_BUFFER_SIZE);
		} catch (IOException e) {
			throw new ModelException("Error reading input", e);
		}
		inputLength = len;
		if (len == -1) {
			return false;
		}
		readPosition = 0;
		return true;
	}

	private void refillStrict() {
		if (!refill()) {
			throw new ModelException("Unexpected EOF");
		}
	}

	/**
	 * seek for the next expected significant character; if there is a match, return
	 * the next buffer index without writing back to readPosition; the caller is
	 * expected to update readPosition as needed. If there is not a match, return
	 * the negative value of the next significant character; write the position of
	 * that character back to readPosition
	 * 
	 * @param input the input buffer
	 * @param rp    the read position to begin from
	 * @param seek  the happy path expected character
	 * @return the read position immediately following the seek character if found,
	 *         otherwise the negative value of the significant character that was
	 *         found
	 */
	private int seekChar(char[] input, int rp, char seek) {
		if (rp < inputLength) {
			char inputChar = input[rp];
			if (inputChar == seek) {
				return rp + 1;
			}
			if (inputChar > ' ') {
				readPosition = rp;
				return -inputChar;
			}
			++rp;
		}
		return seekCharLoop(input, rp, seek);
	}

	/**
	 * seek for the next significant character; if there is a match, return the next
	 * buffer index without writing back to readPosition; the caller is expected to
	 * update readPosition as needed. If there is not a match, return the negative
	 * value of the next significant character; write the position of that character
	 * back to readPosition
	 * 
	 * @param input the input buffer
	 * @param seek  the happy path expected character
	 * @return the read position immediately following the seek character if found,
	 *         otherwise the negative value of the significant character that was
	 *         found
	 */
	private int seekChar(char[] input, char seek) {
		int rp = readPosition;
		if (rp < inputLength) {
			char inputChar = input[rp++];
			if (inputChar == seek) {
				return rp;
			}
			if (inputChar > ' ') {
				return -inputChar;
			}
		}
		return seekCharLoop(input, rp, seek);
	}

	private int seekCharLoop(char[] input, int rp, char seek) {
		final int wp = inputLength;
		for (; rp < wp; rp++) {
			char inputChar = input[rp];
			if (inputChar > ' ') {
				if (inputChar == seek) {
					return rp + 1;
				}
				readPosition = rp;
				return -inputChar;
			}
		}
		return refillSeekChar(input, seek);
	}

	private int refillSeekChar(char[] input, char seek) {
		refillStrict();
		int rp = 0;
		int limit = SEEK_LIMIT;
		while (true) {
			int wp = inputLength;
			for (; rp < wp; rp++) {
				char inputChar = input[rp];
				if (inputChar > ' ') {
					if (inputChar == seek) {
						return rp + 1;
					}
					readPosition = rp;
					return -inputChar;
				}
			}
			// no token in this buffer; account for the characters skipped
			if ((limit -= wp) < 0) {
				throw new ModelException("No token found after " + SEEK_LIMIT + " characters");
			}
			refillStrict();
			rp = 0;
		}
	}

	protected final String describe() {
		int start = readPosition - 10;
		if (start < 0) {
			start = 0;
		}
		int end = start + 20;
		if (end > inputLength) {
			end = inputLength;
		}
		if (end < start) {
			end = start;
		}
		return String.valueOf(input, start, end - start);
	}

	@Override
	public Object parse() {
		var buf = input;
		int rp = seekChar(buf, 'n');
		switch (rp) {
		case -'{':
			return parser.parseObject(models.mapModel);
		case -'[':
			return parser.parseList(models.listModel);
		case -'"':
			return parser.parseString().toString();
		case -'t':
		case -'f':
			return parser.parseBoolean();
		default:
			if (rp >= 0) {
				expect(buf, rp, 'u', 'l', 'l', -1);
				return null;
			}
			return models.numberModel.parse(parser);
		}
	}

	@Override
	public <T> T parseObject(ObjectModel<T> model) {
		final var parser = this.parser;
		final var input = this.input;
		int rp = seekChar(input, '{');
		if (rp < 0) {
			return expectNull(rp);
		}
		final Object maker = objectMaker(model);
		rp = seekChar(input, rp, '"');
		if (rp == -'}') {
			++readPosition;
			return model.make(maker);
		}
		if (rp < 0) {
			throwUnexpected((char) -rp);
		}
		final CharArraySequence cas = this.charArraySequence;
		CharArraySequence fieldName = parseQuotedString(cas, input, rp);
		while (true) {
			var field = parser.parseObjectField(model, fieldName);
			rp = seekChar(input, ':');
			if (rp < 0) {
				throwUnexpected((char) -rp);
			}
			readPosition = rp;
			if (field != null) {
				field.parse(maker, parser);
			} else {
				parser.parse();
			}
			rp = seekChar(input, ',');
			if (rp == -'}') {
				++readPosition;
				return model.make(maker);
			}
			if (rp < 0) {
				throwUnexpected((char) -rp);
			}
			rp = seekChar(input, rp, '"');
			if (rp < 0) {
				throwUnexpected((char) -rp);
			}
			fieldName = parseQuotedString(cas, input, rp);
		}
	}

	private <T> T expectNull(int negativeChar) {
		char c = (char) -negativeChar;
		if (c != 'n') {
			throwUnexpected(c);
		}
		expect(input, readPosition + 1, 'u', 'l', 'l', -1);
		return null;
	}

	private ModelException throwUnexpected(char c) {
		throw new ModelException("Unexpected character " + c + " in " + describe());
	}

	@Override
	public <T> Field parseObjectField(
			ObjectModel<T> model, CharSequence field) {
		Field mfield = model.getField(field);
		return mfield;
	}

	@Override
	public <T> T parseList(ListModel<T> definition) {
		final var parser = this.parser;
		var input = this.input;
		int rp = seekChar(input, '[');
		if (rp < 0) {
			return expectNull(rp);
		}
		final Object maker = listMaker(definition);
		rp = seekChar(input, rp, ']');
		if (rp >= 0) {
			readPosition = rp;
			return definition.make(maker);
		}
		while (true) {
			definition.parseItem(maker, parser);
			rp = seekChar(input, ',');
			if (rp < 0) {
				break;
			}
			readPosition = rp;
		}
		if (rp != -']') {
			throwUnexpected((char) -rp);
		}
		++readPosition;
		return definition.make(maker);
	}

	@Override
	public boolean parseNull() {
		var input = this.input;
		int rp = seekChar(input, 'n');
		if (rp > 0) {
			expect(input, rp, 'u', 'l', 'l', -1);
			return true;
		}
		return false;
	}

	@Override
	public int parseInt() {
		final var buf = input;
		final int orp = seekChar(buf, '-');
		final boolean negative = orp >= 0;
		int rp = negative ? orp : readPosition;
		if (inputLength - rp < 12) {
			if (negative) {
				readPosition = rp;
			}
			return parseIntSlow(negative);
		}
		char c = negative ? buf[rp] : (char) -orp;
		int val = 0;
		for (int i = 0; i < 9; i++) {
			char d = (char) (c - '0');
			if (d >= 10) {
				readPosition = rp;
				if (negative) {
					val = -val;
				}
				return val;
			}
			val = val * 10 + d;
			c = buf[++rp];
		}
		char d = (char) (c - '0');
		if (d >= 10) {
			readPosition = rp;
			return negative ? -val : val;
		}
		readPosition = rp + 1;
		// Check 11th char is NOT a digit AND val won't overflow
		if (val < 214_748_364 && (char) (buf[rp + 1] - '0') >= 10) {
			val = val * 10 + d;
			return negative ? -val : val;
		}
		return intBoundary(val, d, negative);
	}

	private int parseIntSlow(boolean negative) {
		char c = peek();
		int val = 0;
		for (int i = 0; i < 9; i++) {
			char d = (char) (c - '0');
			if (d >= 10) {
				if (negative) {
					val = -val;
				}
				return val;
			}
			val = val * 10 + d;
			c = advancePeek();
		}
		char d = (char) (c - '0');
		if (d >= 10) {
			return negative ? -val : val;
		}
		c = advancePeek();
		// Check 11th char is NOT a digit AND val won't overflow
		if (val < 214_748_364 && (char) (c - '0') >= 10) {
			val = val * 10 + d;
			return negative ? -val : val;
		}
		return intBoundary(val, d, negative);
	}

	private int intBoundary(int val, char d, boolean negative) {
		if (val > 214_748_364 || (char) (peek() - '0') < 10) {
			// fail rather than silently accepting a truncated value
			throwNumberOutOfRange();
		}
		if (val == 214_748_364) {
			// the magnitude is at the boundary of an int
			int maxDigit = negative ? 8 : 7;
			if (d == maxDigit) {
				return negative ? Integer.MIN_VALUE : Integer.MAX_VALUE;
			}
			if (d > maxDigit) {
				throwNumberOutOfRange();
			}
		}
		val = val * 10 + d;
		if (negative) {
			val = -val;
		}
		return val;
	}

	private void throwNumberOutOfRange() {
		throw new ModelException("Number is out of range: " + describe());
	}

	@Override
	public long parseLong() {
		final var buf = input;
		final int orp = seekChar(buf, '-');
		final boolean negative = orp >= 0;
		int rp = negative ? orp : readPosition;
		if (inputLength - rp < 21) {
			if (negative) {
				readPosition = rp;
			}
			return parseLongSlow(negative);
		}
		char c = negative ? buf[rp] : (char) -orp;
		long val = 0;
		for (int i = 0; i < 18; i++) {
			char d = (char) (c - '0');
			if (d >= 10) {
				readPosition = rp;
				return negative ? -val : val;
			}
			val = val * 10 + d;
			c = buf[++rp];
		}
		char d = (char) (c - '0');
		if (d >= 10) {
			readPosition = rp;
			return negative ? -val : val;
		}
		readPosition = rp + 1;
		// Check 20th char is NOT a digit AND val won't overflow
		if (val < 922_337_203_685_477_580L && (char) (buf[rp + 1] - '0') >= 10) {
			val = val * 10 + d;
			return negative ? -val : val;
		}
		return longBoundary(val, d, negative);
	}

	private long parseLongSlow(boolean negative) {
		char c = peek();
		long val = 0;
		for (int i = 0; i < 18; i++) {
			char d = (char) (c - '0');
			if (d >= 10) {
				if (negative) {
					val = -val;
				}
				return val;
			}
			val = val * 10 + d;
			c = advancePeek();
		}
		char d = (char) (c - '0');
		if (d >= 10) {
			return negative ? -val : val;
		}
		c = advancePeek();
		// Check 20th char is NOT a digit AND val won't overflow
		if (val < 922_337_203_685_477_580L && (char) (c - '0') >= 10) {
			val = val * 10 + d;
			return negative ? -val : val;
		}
		return longBoundary(val, d, negative);
	}

	private long longBoundary(long val, char d, boolean negative) {
		if (val > 922_337_203_685_477_580L || (char) (peek() - '0') < 10) {
			// fail rather than silently accepting a truncated value
			throwNumberOutOfRange();
		}
		if (val == 922_337_203_685_477_580L) {
			// the magnitude is at the boundary of a long
			int maxDigit = negative ? 8 : 7;
			if (d == maxDigit) {
				return negative ? Long.MIN_VALUE : Long.MAX_VALUE;
			}
			if (d > maxDigit) {
				throwNumberOutOfRange();
			}
		}
		val = val * 10 + d;
		if (negative) {
			val = -val;
		}
		return val;
	}

	@Override
	public float parseFloat() {
		var cas = parseString();
		if (cas == null) {
			return Float.NaN;
		}
		return (float) FloatingParser.parseNumber(cas.buffer, cas.start, cas.len);
	}

	@Override
	public double parseDouble() {
		var cas = parseString();
		if (cas == null) {
			return Double.NaN;
		}
		return FloatingParser.parseNumber(cas.buffer, cas.start, cas.len);
	}

	@Override
	public BigInteger parseBigInteger() {
		CharSequence token = parseBigNumberToken();
		if (token == null) {
			return null;
		}
		return new BigInteger(token.toString());
	}

	@Override
	public BigDecimal parseBigDecimal() {
		CharSequence token = parseBigNumberToken();
		if (token == null) {
			return null;
		}
		if (token instanceof CharArraySequence cas) {
			return new BigDecimal(cas.buffer, cas.start, cas.len);
		}
		return new BigDecimal(token.toString());
	}

	/**
	 * Scan the next significant token, which must be either a quoted string or a
	 * bare numeric token, and return its content as a {@link CharSequence}. Returns
	 * null for a null token.
	 */
	private CharSequence parseBigNumberToken() {
		final var buf = input;
		int rp = seekChar(buf, '"');
		if (rp >= 0) {
			readPosition = rp;
			return parseQuotedString(charArraySequence, buf, rp);
		}
		char c = (char) -rp;
		if (c == 'n') {
			expect(input, readPosition + 1, 'u', 'l', 'l', -1);
			return null;
		}
		if (c == '-' || c == '+' || (c >= '0' && c <= '9')) {
			return parseBareNumericToken(input);
		}
		throw throwUnexpected(c);
	}

	/**
	 * Scan a bare numeric token, growing the backing buffer as needed so that
	 * tokens of arbitrary length are supported. Scanning stops at the first token
	 * terminator, which is left positioned for the caller to consume.
	 */
	private CharArraySequence parseBareNumericToken(final char[] in) {
		int start = readPosition;
		int rp = start;
		int wp = inputLength;

		// Happy path: scan directly in input without copying
		while (rp < wp) {
			char c = in[rp];
			if (c <= ' ' || c == ',' || c == ']' || c == '}' || c == '"' || c == ':') {
				readPosition = rp;
				var seq = charArraySequence;
				seq.start = start;
				seq.len = rp - start;
				return seq;
			}
			rp++;
		}

		// Slow path: token crosses a buffer boundary, copy prefix to overflow
		char[] out = overflow;
		int len = wp - start;
		if (len > out.length) {
			out = growOutput(out, Math.max(len, out.length + (out.length >> 1) + 1), false);
		}
		System.arraycopy(in, start, out, 0, len);

		while (true) {
			if (!refill()) {
				var seq = new CharArraySequence(out);
				seq.start = 0;
				seq.len = len;
				return seq;
			}
			rp = 0;
			wp = inputLength;

			int avail = wp - rp;
			int required = len + avail;
			if (required > out.length) {
				out = growOutput(out, Math.max(required, out.length + (out.length >> 1) + 1), false);
			}

			for (int i = 0; i < avail; i++) {
				char c = in[rp + i];
				if (c <= ' ' || c == ',' || c == ']' || c == '}' || c == '"' || c == ':') {
					readPosition = rp + i;
					var seq = new CharArraySequence(out);
					seq.start = 0;
					seq.len = len + i;
					return seq;
				}
				out[len + i] = c;
			}

			len += avail;
		}
	}

	@Override
	public boolean parseBoolean() {
		var input = this.input;
		int rp = seekChar(input, 't');
		if (rp > 0) {
			expect(input, rp, 'r', 'u', 'e', -1);
			return true;
		}
		if (rp == -'f') {
			expect(input, readPosition + 1, 'a', 'l', 's', 'e');
			return false;
		}
		throw throwUnexpected((char) -rp);
	}

	private void expect(char[] buf, int rp, int c1, int c2, int c3, int c4) {
		int room = inputLength - rp;
		if (room > 3) {
			if (buf[rp++] != c1 || buf[rp++] != c2 || buf[rp++] != c3 || (c4 != -1 && c4 != buf[rp++])) {
				throwUnexpected(buf[rp - 1]);
			}
			readPosition = rp;
		} else {
			readPosition = rp;
			expectSlow(c1, c2, c3, c4);
		}
	}

	private void expectSlow(int c1, int c2, int c3, int c4) {
		if (peekAdvance() != c1 || peekAdvance() != c2 || peekAdvance() != c3 || (c4 != -1 && c4 != peekAdvance())) {
			throwUnexpected(input[readPosition - 1]);
		}
	}

	@Override
	public UUID parseUUID() {
		final var buf = input;
		int rp = seekChar(buf, '"');
		if (rp < 0) {
			return expectNull(rp);
		}
		int rem = inputLength - rp;
		if (rem >= 37) {
			readPosition = rp + 37;
			return parseUUIDFast(buf, rp);
		}
		return parseUUIDBoundary(buf, rp, rem);
	}

	private UUID parseUUIDBoundary(char[] buf, int rp, int rem) {
		final var ov = overflow;
		System.arraycopy(buf, rp, ov, 0, rem);
		int needed = 37 - rem;
		while (needed > 0) {
			refillStrict();
			int take = Math.min(needed, inputLength);
			System.arraycopy(input, 0, ov, 37 - needed, take);
			readPosition = take;
			needed -= take;
		}
		return parseUUIDFast(ov, 0);
	}

	private UUID parseUUIDFast(char[] buf, int rp) {
		if (((buf[rp + 8] ^ '-')
				| (buf[rp + 13] ^ '-')
				| (buf[rp + 18] ^ '-')
				| (buf[rp + 23] ^ '-')
				| (buf[rp + 36] ^ '"')) != 0) {
			throwInvalidUUID();
		}

		// Each parseHex8 returns a 32-bit unsigned value in the low bits,
		// or a negative value (< 0) if any of the 8 chars was invalid.
		long p0 = parseHex8(buf, rp, rp + 4);
		long p1 = parseHex8(buf, rp + 9, rp + 14);
		long p2 = parseHex8(buf, rp + 19, rp + 24);
		long p3 = parseHex8(buf, rp + 28, rp + 32);

		if ((p0 | p1 | p2 | p3) < 0) {
			throwInvalidUUID();
		}

		long msb = (p0 << 32) | p1;
		long lsb = (p2 << 32) | p3;
		return new UUID(msb, lsb);
	}

	private static long parseHex8(char[] buf, int pA, int pB) {
		char c0 = buf[pA], c1 = buf[pA + 1], c2 = buf[pA + 2], c3 = buf[pA + 3];
		char c4 = buf[pB], c5 = buf[pB + 1], c6 = buf[pB + 2], c7 = buf[pB + 3];
		if (((c0 | c1 | c2 | c3 | c4 | c5 | c6 | c7) & 0xFF80) != 0) {
			return -1L;
		}
		int d0 = HEX_VAL[c0], d1 = HEX_VAL[c1], d2 = HEX_VAL[c2], d3 = HEX_VAL[c3];
		int d4 = HEX_VAL[c4], d5 = HEX_VAL[c5], d6 = HEX_VAL[c6], d7 = HEX_VAL[c7];
		// int-to-long widening sign-extends bit 31 across bits 32..63;
		// masking with 0x8000_0000_0000_0000L keeps ONLY bit 63 (0 for valid, 1 for
		// -1).
		long err = ((long) (d0 | d1 | d2 | d3 | d4 | d5 | d6 | d7)) & 0x8000_0000_0000_0000L;
		long val = ((long) d0 << 28) | ((long) d1 << 24) | ((long) d2 << 20) | ((long) d3 << 16)
				| ((long) d4 << 12) | ((long) d5 << 8) | ((long) d6 << 4) | d7;
		return err | val;
	}

	private void throwInvalidUUID() {
		throw new IllegalArgumentException("Illegal UUID format " + describe());
	}

	@Override
	public CharArraySequence parseString() {
		final var input = this.input;
		final int rp = seekChar(input, '"');
		if (rp >= 0) {
			return parseQuotedString(charArraySequence, input, rp);
		}
		char c = (char) -rp;
		if (c == 'n') {
			expect(input, readPosition + 1, 'u', 'l', 'l', -1);
			return null;
		}
		if (c == '-' || ((char) (c - '0')) < 10 || c == 'I' || c == 'N') {
			return parseBareNumericToken(input);
		}
		throw throwUnexpected(c);
	}

	private CharArraySequence parseQuotedString(CharArraySequence cas, char[] buf, int start) {
		final int end = inputLength;
		int strPos = start;
		for (; strPos < end; strPos++) {
			char nc = buf[strPos];
			if (nc == '"') {
				cas.start = start;
				cas.len = strPos - start;
				readPosition = ++strPos;
				return cas;
			}
			if (nc == '\\') {
				// pessimistic fallback
				break;
			}
		}
		return parseCharSequence(buf, start, strPos);
	}

	private CharArraySequence parseCharSequence(char[] input, int inStart, int inBreak) {
		var output = overflow;
		int inputLength = this.inputLength;
		int writePos = inBreak - inStart;
		if (writePos > 0) {
			if (writePos > output.length) {
				output = growOutput(output, writePos, false);
			}
			System.arraycopy(input, inStart, output, 0, writePos);
		}
		int rp = inStart = inBreak;
		while (true) {
			if (rp == inputLength) {
				int len = rp - inStart;
				if (len > 0) {
					int newPos = writePos + len;
					if (newPos > output.length) {
						output = growOutput(output, newPos, false);
					}
					System.arraycopy(input, inStart, output, writePos, len);
					writePos = newPos;
				}
				refillStrict();
				rp = inStart = 0;
				inputLength = this.inputLength;
			}
			char r = input[rp++];
			if (r == '"') {
				int len = rp - inStart - 1;
				if (len > 0) {
					int newPos = writePos + len;
					if (newPos > output.length) {
						output = growOutput(output, newPos, true);
					}
					System.arraycopy(input, inStart, output, writePos, len);
					writePos = newPos;
				}
				readPosition = rp;
				var seq = new CharArraySequence(output);
				seq.start = 0;
				seq.len = writePos;
				return seq;
			}
			if (r == '\\') {
				int len = rp - inStart - 1;
				int needed = writePos + len + 2;
				if (needed > output.length) {
					output = growOutput(output, needed, false);
				}
				if (len > 0) {
					System.arraycopy(input, inStart, output, writePos, len);
					writePos += len;
				}
				if (rp == inputLength) {
					refillStrict();
					rp = inStart = 0;
					inputLength = this.inputLength;
				}
				r = input[rp++];
				int result = switch (r) {
				case 'n' -> '\n';
				case 'r' -> '\r';
				case 't' -> '\t';
				case 'f' -> '\f';
				case 'b' -> '\b';
				case 'u' -> {
					if (inputLength - rp >= 4) {
						char c0 = input[rp], c1 = input[rp + 1], c2 = input[rp + 2], c3 = input[rp + 3];
						if (((c0 | c1 | c2 | c3) & 0xFF80) == 0) {
							int d0 = HEX_VAL[c0], d1 = HEX_VAL[c1], d2 = HEX_VAL[c2], d3 = HEX_VAL[c3];
							if ((d0 | d1 | d2 | d3) >= 0) {
								rp += 4;
								yield (d0 << 12) | (d1 << 8) | (d2 << 4) | d3;
							}
						}
					}
					int res = parseUnicodeEscapeSlow(input, rp, inputLength);
					rp = readPosition;
					inputLength = this.inputLength;
					yield res;
				}
				default -> r;
				};
				if (result >= 0) {
					if (result <= 0xFFFF) {
						output[writePos++] = (char) result;
					} else {
						output[writePos++] = Character.highSurrogate(result);
						output[writePos++] = Character.lowSurrogate(result);
					}
				}
				inStart = rp;
			}
			for (; rp < inputLength; rp++) {
				r = input[rp];
				if (r == '"' || r == '\\') {
					break;
				}
			}
		}
	}

	@SuppressWarnings("PMD.AvoidBranchingStatementAsLastInLoop")
	private int parseUnicodeEscapeSlow(char[] input, int rp, int wp) {
		int accum = 0;
		boolean ec6 = false;
		int chars = 0;
		while (true) {
			if (rp == wp) {
				refillStrict();
				rp = 0;
				wp = inputLength;
			}
			char r = input[rp++];
			int p = r < 128 ? HEX_VAL[r] : -1;
			if (p >= 0) {
				accum = (accum << 4) | p;
				++chars;
				if (!ec6) {
					if (chars == 4) {
						readPosition = rp;
						return accum;
					}
				} else if (accum > 0x10FFFF) {
					readPosition = rp - 1;
					return -1;
				}
				continue;
			}
			if (r == '}' && ec6 && chars > 0) {
				readPosition = rp;
				return accum;
			}
			if (r == '{' && chars == 0) {
				ec6 = true;
				continue;
			}
			// drop invalid: rewind rp so the invalid character is kept as normal text
			readPosition = rp - 1;
			return -1;
		}
	}

	private static char[] growOutput(char[] output, int targetSize, boolean terminal) {
		if (targetSize > 268_435_456) {
			throw new ModelException("Target string length " + targetSize + " is too large, the input is suspicious");
		}
		int newSize = terminal ? targetSize : Math.min(268_435_456, Integer.highestOneBit(targetSize - 1) << 1);
		return Arrays.copyOf(output, newSize);
	}

	@Override
	public <T extends TemporalAccessor> T parseTemporal(TemporalType<T> type) {
		var buf = input;
		int rp = seekChar(buf, '\"');
		if (rp < 0) {
			return expectNull(rp);
		}
		var builder = TemporalType.builder();
		if (rp == inputLength) {
			refillStrict();
			rp = 0;
		}
		readPosition = rp;
		char c = input[rp];
		if (((char) (c - '0')) < 10) {
			parseStandardDate(builder);
		} else if (c == '+') {
			++readPosition;
			parseExtendedDate(builder, 1);
		} else if (c == '-') {
			if (advancePeek() == '-') {
				++readPosition;
				parseMonthDay(builder);
			} else {
				// If not --, it's a negative Year
				parseExtendedDate(builder, -1);
			}
		} else if (c == 'T') {
			builder.format = TemporalType.Format.TIME;
			parseTime(builder);
		} else if (c == 'Z') {
			++readPosition;
			builder.format = TemporalType.Format.OFFSET;
			builder.isUtc = true;
		} else {
			throw new ModelException("Unexpected date/time format " + describe());
		}
		if (peekAdvance() != '"') {
			throw new ModelException("Expected ending quote " + describe());
		}
		return type.from(builder);
	}

	private void parseMonthDay(TemporalType.Builder res) {
		res.month = parseByte(-1);
		res.day = parseByte('-');
		res.format = TemporalType.Format.MONTH_DAY;
	}

	private void parseStandardDate(TemporalType.Builder res) {
		res.year = parseInt(4);
		if ((res.month = parseByte('-')) == 0) {
			if (peek() == ':') {
				// Special case: input was actually HH:mm (Year was 2 digits)
				parseTimeFromYear(res);
			} else {
				res.format = TemporalType.Format.YEAR;
			}
		} else {
			parseDayTime(res);
		}
	}

	private void parseTimeFromYear(TemporalType.Builder res) {
		res.hour = (byte) res.year;
		res.year = 0;
		res.format = TemporalType.Format.TIME;
		res.minute = parseByte(':');
		res.second = parseByte(':');
		parseNanos(res);
		parseZone(res);
	}

	private void parseExtendedDate(TemporalType.Builder res, int sign) {
		int parsed = parseInt(10);
		if ((res.month = parseByte('-')) == 0) {
			if (peek() == ':') {
				// Special case: input was actually +HH:mm or -HHmmss
				res.format = TemporalType.Format.OFFSET;
				parseZone(res, parsed, sign);
			} else {
				res.year = sign * parsed;
				res.format = TemporalType.Format.YEAR;
			}
		} else {
			res.year = sign * parsed;
			parseDayTime(res);
		}
	}

	private void parseDayTime(TemporalType.Builder res) {
		if ((res.day = parseByte('-')) == 0) {
			res.format = TemporalType.Format.YEAR_MONTH;
		} else {
			// 3. Time Part
			char t = peek();
			if (t == 'T') {
				res.format = TemporalType.Format.DATE_TIME;
				parseTime(res);
			} else {
				res.format = TemporalType.Format.DATE;
			}
		}
	}

	private void parseTime(TemporalType.Builder res) {
		res.hour = parseByte('T');
		res.minute = parseByte(':');
		res.second = parseByte(':');

		// Sub-seconds
		parseNanos(res);
		parseZone(res);
	}

	private void parseNanos(TemporalType.Builder res) {
		char dot = peek();
		if (dot == '.') {
			++readPosition;
			res.nanos = parseNanosDigits();
		}
	}

	private int parseNanosDigits() {
		int pos = readPosition;
		if (pos + 9 < inputLength) {
			char[] b = input;
			int val = 0;
			int i = 0;
			for (; i < 9; i++) {
				char d = (char) (b[pos] - '0');
				if (d >= 10) {
					break;
				}
				val = val * 10 + d;
				pos++;
			}
			readPosition = pos;
			return val * SCALE[i];
		}
		return parseNanosSlow();
	}

	private int parseNanosSlow() {
		char c = peek();
		int val = 0;
		int i = 0;
		for (; i < 9; i++) {
			char d = (char) (c - '0');
			if (d >= 10) {
				break;
			}
			val = val * 10 + d;
			c = advancePeek();
		}
		return val * SCALE[i];
	}

	private void parseZone(TemporalType.Builder res) {
		int sign = 0;
		char off = peek();
		if (off == 'Z') {
			res.isUtc = true;
			++readPosition;
		} else if (off == '+') {
			sign = 1;
		} else if (off == '-') {
			sign = -1;
		}
		if (sign != 0) {
			byte h = parseByte(off);
			byte m = parseByte(':');
			byte s = parseByte(':');
			res.offsetTotalSeconds = sign * (h * 3600 + m * 60 + s);
			if (res.format == TemporalType.Format.TIME) {
				res.format = TemporalType.Format.OFFSET_TIME;
			}
		}
		parseZoneId(res);
	}

	private void parseZoneId(TemporalType.Builder res) {
		int rp = readPosition;
		int wp = inputLength;
		if (rp == wp) {
			if (!refill()) {
				return;
			}
			rp = 0;
			wp = inputLength;
		}
		char[] buf = input;
		if (buf[rp] == '[') {
			int start = ++rp;
			while (rp < wp) {
				if (buf[rp++] == ']') {
					res.zoneId = new String(buf, start, rp - start - 1);
					readPosition = rp;
					return;
				}
			}
			parseZoneIdSlow(res, buf, start, rp - start);
		}
	}

	private void parseZoneIdSlow(TemporalType.Builder res, char[] buf, int start, int initialLen) {
		var ov = overflow;
		int op = initialLen;
		if (op > ov.length) {
			throw new ModelException("Zone ID too long " + describe());
		}
		System.arraycopy(buf, start, ov, 0, op);
		while (refill()) {
			int rp = 0;
			int wp = inputLength;
			while (rp < wp) {
				char c = buf[rp++];
				if (c == ']') {
					res.zoneId = new String(ov, 0, op);
					readPosition = rp;
					return;
				}
				if (op == ov.length) {
					throw new ModelException("Zone ID too long " + describe());
				}
				ov[op++] = c;
			}
		}
		throw new ModelException("Expected closing ] " + describe());
	}

	private void parseZone(TemporalType.Builder res, int parsedHour, int sign) {
		int m = parseByte(':');
		int s = parseByte(':');
		res.offsetTotalSeconds = sign * (parsedHour * 3600 + m * 60 + s);
		parseZoneId(res);
	}

	private int parseInt(int max) {
		int pos = readPosition;
		// Fast path: digits are already in the current buffer
		if (pos + max < inputLength) {
			char[] b = input;
			char c = b[pos];
			int val = 0;
			for (int i = 0; i < max; i++) {
				c = (char) (c - '0');
				if (c >= 10) {
					break;
				}
				val = val * 10 + c;
				c = b[++pos];
			}
			readPosition = pos;
			return val;
		} else {
			return (int) parseSlow(max, -1);
		}
	}

	private byte parseByte(int skipFirst) {
		int pos = readPosition;
		if (pos + 3 < inputLength) {
			char[] b = input;
			char c = b[pos];
			if (c == skipFirst) {
				c = b[++pos];
			}
			c = (char) (c - '0');
			if (c >= 10) {
				return 0;
			}
			byte val = (byte) c;
			c = (char) (b[++pos] - '0');
			if (c < 10) {
				++pos;
				val = (byte) (10 * val + c);
			}
			readPosition = pos;
			return val;
		} else {
			return (byte) parseSlow(2, skipFirst);
		}
	}

	private long parseSlow(int max, int skipFirst) {
		char c = peek();
		if (c == skipFirst) {
			c = advancePeek();
		}
		long val = 0;
		// Slow path: component crosses buffer boundary
		for (int i = 0; i < max; i++) {
			c = (char) (c - '0');
			if (c >= 10) {
				break;
			}
			val = val * 10 + c;
			c = advancePeek();
		}
		return val;
	}

	private char peek() {
		if (readPosition >= inputLength && !refill())
			return '\0';
		return input[readPosition];
	}

	private char advancePeek() {
		if (++readPosition >= inputLength && !refill())
			return '\0';
		return input[readPosition];
	}

	private char peekAdvance() {
		if (readPosition >= inputLength && !refill())
			return '\0';
		return input[readPosition++];
	}

}
