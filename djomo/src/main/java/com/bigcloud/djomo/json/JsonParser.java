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

public class JsonParser extends BaseParser implements Parser, AutoCloseable {
	// Scale to 9 digits: index 0 (0 digits) to index 9 (9 digits)
	private static final int[] SCALE = { 0, 100_000_000, 10_000_000, 1_000_000, 100_000, 10_000, 1_000, 100, 10, 1 };

	/**
	 * Limit on how many consecutive non-token characters (whitespace or ',')
	 * {@link #seekChar(char[], char)} will skip before giving up and throwing a
	 * {@link ModelException}. A stream consisting only of non-token characters (for
	 * example, a maliciously endless input) would otherwise pin {@code seekChar()}
	 * forever.
	 */
	private static final int SEEK_LIMIT = 10_000;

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
		this.source = config.docLimit() > 0 ? new DocLimitingReader(source, config.docLimit()) : source;
		buffers = CharBufferPool.acquire();
		input = buffers.io;
		overflow = buffers.scratch;
		charArraySequence = new CharArraySequence(input);
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			CharBufferPool.release(buffers);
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
	 * @param rp the read position to begin from
	 * @param seek the happy path expected character
	 * @return the read position immediately following the seek character if found,
	 * otherwise the negative value of the significant character that was found
	 */
	private int seekChar(char[] input, int rp, char seek) {
		if (rp < inputLength) {
			char inputChar = input[rp];
			if (inputChar > ' ') {
				if (inputChar == seek) {
					return rp + 1;
				}
				readPosition = rp;
				return -inputChar;
			}
			++rp;
		}
		return seekCharLoop(input, rp, seek);
	}
	/**
	 * seek for the next significant character; if there is a match, return
	 * the next buffer index without writing back to readPosition; the caller is
	 * expected to update readPosition as needed. If there is not a match, return
	 * the negative value of the next significant character; write the position of
	 * that character back to readPosition
	 * 
	 * @param input the input buffer
	 * @param seek the happy path expected character
	 * @return the read position immediately following the seek character if found,
	 * otherwise the negative value of the significant character that was found
	 */
	private int seekChar(char[] input, char seek) {
		int rp = readPosition;
		if (rp < inputLength) {
			char inputChar = input[rp++];
			if (inputChar > ' ') {
				if (inputChar == seek) {
					return rp;
				}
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
	public Object parseObject(ObjectModel model) {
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
	public Field parseObjectField(
			ObjectModel model, CharSequence field) {
		Field mfield = model.getField(field);
		return mfield;
	}

	@Override
	public Object parseList(ListModel definition) {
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
		var buf = input;
		int rp = seekChar(buf, '\"');
		if (rp < 0) {
			return expectNull(rp);
		}
		long msb = 0;
		long lsb = 0;
		int upos = 0;
		while (true) {
			int wp = inputLength;
			while (rp < wp) {
				char ch = buf[rp++];
				switch (upos++) {
				case 18:
					msb = lsb;
					lsb = 0;
				case 8:
				case 13:
				case 23:
					if (ch != '-') {
						readPosition = rp;
						throw new IllegalArgumentException("Illegal UUID format " + describe());
					}
					break;
				case 36:
					readPosition = rp;
					if (ch != '"') {
						throw new IllegalArgumentException("Illegal UUID format " + describe());
					}
					return new UUID(msb, lsb);
				default:
					lsb = lsb << 4;
					switch (ch) {
					case '0':
						break;
					case '1':
						lsb += 1;
						break;
					case '2':
						lsb += 2;
						break;
					case '3':
						lsb += 3;
						break;
					case '4':
						lsb += 4;
						break;
					case '5':
						lsb += 5;
						break;
					case '6':
						lsb += 6;
						break;
					case '7':
						lsb += 7;
						break;
					case '8':
						lsb += 8;
						break;
					case '9':
						lsb += 9;
						break;
					case 'A':
					case 'a':
						lsb += 10;
						break;
					case 'B':
					case 'b':
						lsb += 11;
						break;
					case 'C':
					case 'c':
						lsb += 12;
						break;
					case 'D':
					case 'd':
						lsb += 13;
						break;
					case 'E':
					case 'e':
						lsb += 14;
						break;
					case 'F':
					case 'f':
						lsb += 15;
						break;
					default:
						throw new IllegalArgumentException("Illegal hex char " + ch);
					}
				}
			}
			refillStrict();
			rp = 0;
		}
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
			return parseNumericString(input);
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

	private CharArraySequence parseNumericString(char[] buf) {
		int rp = readPosition;
		int wp = inputLength;
		// CPD-OFF
		int ip = rp;
		// first loop / happy path
		for (; rp < wp; rp++) {
			// System.out.println("Parse loop 1 "+rp+" "+String.valueOf((char) buf[rp]));
			switch (buf[rp]) {
			case ' ':
			case '\t':
			case '\n':
			case '\r':
			case '\f':
			case ',':
			case ']':
			case '}':
				readPosition = rp;
				var seq = charArraySequence;
				seq.start = ip;
				seq.len = rp - ip;
				return seq;
			default:
				break;
			}
		}
		char[] overflowBuf = overflow;
		int readChars = rp - ip;
		System.arraycopy(buf, ip, overflowBuf, 0, readChars);
		boolean finished = false;
		// buffer reload needed
		while (!finished && refill()) {
			rp = 0;
			wp = inputLength;
			PARSE_LOOP: for (; rp < wp; rp++) {
				// System.out.println("Parse loop 2 "+rp+" "+String.valueOf((char) buf[rp]));
				switch (buf[rp]) {
				case ' ':
				case '\t':
				case '\n':
				case '\r':
				case '\f':
				case ',':
				case ']':
				case '}':
					readPosition = rp;
					finished = true;
					break PARSE_LOOP;
				default:
					break;
				}
			}
			if (rp > 0) {
				int newLen = rp + readChars;
				if (newLen > overflowBuf.length) {
					throwNumberOutOfRange();
				}
				readPosition = rp;
				System.arraycopy(buf, 0, overflowBuf, readChars, rp);
				readChars = newLen;
			}
		}
		var seq = new CharArraySequence(overflowBuf);
		seq.start = 0;
		seq.len = readChars;
		return seq;
	}

	private CharArraySequence parseCharSequence(char[] input, int inStart, int inBreak) {
		var output = overflow;
		int outputLength = overflow.length;
		int inputLength = this.inputLength;
		int writePos = inBreak - inStart;
		if (writePos > 0) {
			if (writePos > outputLength) {
				outputLength = expandBuffer(outputLength, writePos, false);
				output = Arrays.copyOf(output, outputLength);
			}
			System.arraycopy(input, inStart, output, 0, writePos);
		}
		int rp = inStart = inBreak;
		while (true) {
			if (rp == inputLength) {
				if (rp > inStart) {
					int len = rp - inStart;
					int newPos = writePos + len;
					if (newPos > outputLength) {
						outputLength = expandBuffer(outputLength, newPos, false);
						output = Arrays.copyOf(output, outputLength);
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
				if (rp - 1 > inStart) {
					int len = rp - inStart - 1;
					int newPos = writePos + len;
					if (newPos > outputLength) {
						outputLength = expandBuffer(outputLength, newPos, true);
						output = Arrays.copyOf(output, outputLength);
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
				if (rp > inStart) {
					int len = rp - inStart - 1;
					int newPos = writePos + len;
					if (newPos > outputLength) {
						outputLength = expandBuffer(outputLength, newPos, false);
						output = Arrays.copyOf(output, outputLength);
					}
					System.arraycopy(input, inStart, output, writePos, len);
					writePos = newPos;
				}
				if (rp == inputLength) {
					refillStrict();
					rp = inStart = 0;
					inputLength = this.inputLength;
				}
				if (outputLength < writePos + 1) {
					outputLength = expandBuffer(outputLength, outputLength + 1, false);
					output = Arrays.copyOf(output, outputLength);
				}
				r = input[rp++];
				int result = switch (r) {
				case 'n' -> '\n';
				case 'r' -> '\r';
				case 't' -> '\t';
				case 'f' -> '\f';
				case 'b' -> '\b';
				case 'u' -> {
					int accum = 0;
					boolean ec6 = false;
					int chars = 0;
					ESCAPE: while (true) {
						if (rp == inputLength) {
							refillStrict();
							rp = inStart = 0;
							inputLength = this.inputLength;
						}
						r = input[rp++];
						int p = 0;
						switch (r) {
						case '0':
							break;
						case '1':
							p = 1;
							break;
						case '2':
							p = 2;
							break;
						case '3':
							p = 3;
							break;
						case '4':
							p = 4;
							break;
						case '5':
							p = 5;
							break;
						case '6':
							p = 6;
							break;
						case '7':
							p = 7;
							break;
						case '8':
							p = 8;
							break;
						case '9':
							p = 9;
							break;
						case 'A':
						case 'a':
							p = 10;
							break;
						case 'B':
						case 'b':
							p = 11;
							break;
						case 'C':
						case 'c':
							p = 12;
							break;
						case 'D':
						case 'd':
							p = 13;
							break;
						case 'E':
						case 'e':
							p = 14;
							break;
						case 'F':
						case 'f':
							p = 15;
							break;
						case '}':
							break ESCAPE;
						case '{':
							if (chars == 0) {
								ec6 = true;
								continue;
							}
						default:
							// drop invalid
							inStart = --rp;
							yield -1;
						}
						accum = accum * 16 + p;
						if (!ec6 && ++chars == 4) {
							break;
						}
					}
					yield (char) accum;
				}
				default -> r;
				};
				if (result != -1) {
					output[writePos++] = (char) result;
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

	private int expandBuffer(int curSize, int targetSize, boolean terminal) {
		if (targetSize > 268435456) {
			throw new ModelException("Target string length " + targetSize + " is too large, the input is suspicious");
		}
		if (terminal) {
			return targetSize;
		}
		while (curSize < targetSize) {
			curSize *= 2;
		}
		if (curSize > 268435456) {
			return targetSize;
		}
		return curSize;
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
		res.year = sign * parseInt(10);
		if ((res.month = parseByte('-')) == 0) {
			if (peek() == ':') {
				// Special case: input was actually +HH:mm or -HHmmss
				res.format = TemporalType.Format.OFFSET;
				parseZone(res, res.year);
				res.year = 0;
			} else {
				res.format = TemporalType.Format.YEAR;
			}
		} else {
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
			int st = ++readPosition;
			int value = parseInt(9);
			int count = readPosition - st;
			if (count < 0) {
				// buffer overflow correction
				count += input.length;
			}
			res.nanos = value * SCALE[count];
		}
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
			if (refill()) {
				rp = 0;
				wp = inputLength;
			} else {
				return;
			}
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
			var ov = overflow;
			// buffer overflow
			int op = rp - start;
			System.arraycopy(buf, start, ov, 0, op);
			if (refill()) {
				rp = 0;
				wp = inputLength;
				char c;
				while (rp < wp) {
					c = buf[rp++];
					if (c == ']') {
						res.zoneId = new String(ov, 0, op);
						readPosition = rp;
						return;
					}
					ov[op++] = c;
				}
			}
			throw new ModelException("Expected closing ] " + describe());
		}
	}

	private void parseZone(TemporalType.Builder res, int parsedHour) {
		int sign = parsedHour > 0 ? 1 : -1;
		parsedHour *= sign;
		int h = parsedHour < 99 ? parsedHour : parsedHour < 9999 ? parsedHour / 100 : parsedHour / 10000;
		int m = parsedHour < 99 ? parseByte(':') : parsedHour < 9999 ? parsedHour % 100 : parsedHour / 100 % 100;
		int s = parsedHour < 9999 ? parseByte(':') : parsedHour % 10;
		res.offsetTotalSeconds = sign * (h * 3600 + m * 60 + s);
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
