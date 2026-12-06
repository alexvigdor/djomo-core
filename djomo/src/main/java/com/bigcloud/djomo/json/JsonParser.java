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
	 * Limit on how many consecutive non-token characters (whitespace or
	 * ',') {@link #seek()} will skip before giving up and throwing a
	 * {@link ModelException}. A stream consisting only of non-token characters (for
	 * example, a maliciously endless input) would otherwise pin {@code seek()}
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
			len = source.read(input, 0 , CharBufferPool.IO_BUFFER_SIZE);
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

	private char seek() {
		int rp = readPosition;
		int wp = inputLength;
		if (rp < wp) {
			char c = input[rp];
			if (c > ' ') {
				return c;
			}
			return seek(rp + 1, wp);
		}
		return refillSeek();
	}

	private char seekAdvance() {
		int rp = readPosition;
		int wp = inputLength;
		if (rp < wp) {
			char c = input[rp];
			if (c > ' ') {
				readPosition = rp + 1;
				return c;
			}
			return seekAdvance(rp + 1, wp);
		}
		return refillSeekAdvance();
	}

	private char seek(int rp, int wp) {
		var buf = input;
		for (; rp < wp; rp++) {
			char c = buf[rp];
			if (c > ' ') {
				readPosition = rp;
				return c;
			}
		}
		return refillSeek();
	}

	private char seekAdvance(int rp, int wp) {
		var buf = input;
		for (; rp < wp; rp++) {
			char c = buf[rp];
			if (c > ' ') {
				readPosition = rp + 1;
				return c;
			}
		}
		return refillSeekAdvance();
	}

	private char refillSeekAdvance() {
		char c = refillSeek();
		++readPosition;
		return c;
	}

	private char refillSeek() {
		refillStrict();
		var buf = input;
		int rp = 0;
		int limit = SEEK_LIMIT;
		while (true) {
			int wp = inputLength;
			int start = rp;
			for (; rp < wp; rp++) {
				char c = buf[rp];
				if (c > ' ') {
					readPosition = rp;
					return c;
				}
			}
			// no token in this buffer; account for the characters skipped
			if ((limit -= wp - start) < 0) {
				throw new ModelException("No token found after " + SEEK_LIMIT + " characters, the input is suspicious");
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
		switch (seek()) {
		case '{':
			return parser.parseObject(models.mapModel);
		case '[':
			return parser.parseList(models.listModel);
		case '"':
			return parser.parseString().toString();
		case 't':
		case 'f':
			return parser.parseBoolean();
		case 'n':
			parser.parseNull();
			return null;
		default:
			return models.numberModel.parse(parser);
		}
	}

	@Override
	public Object parseObject(ObjectModel model) {
		final var parser = this.parser;
		char c = seekAdvance();
		if (c != '{') {
			if (c == 'n') {
				--readPosition;
				parser.parseNull();
				return null;
			}
			throwUnexpected(c);
		}
		final Object maker = objectMaker(model);
		c = seek();
		if (c == '}') {
			readPosition++;
			return model.make(maker);
		}
		while (true) {
			CharSequence fieldName = parseString();
			var field = parser.parseObjectField(model, fieldName);
			c = seekAdvance();
			if (c != ':') {
				throwUnexpected(c);
			}
			if (field != null) {
				field.parse(maker, parser);
			} else {
				parser.parse();
			}
			c = seekAdvance();
			if (c == '}') {
				return model.make(maker);
			}
			if (c != ',') {
				throwUnexpected(c);
			}
		}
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
		char c = seekAdvance();
		if (c != '[') {
			if (c == 'n') {
				--readPosition;
				parser.parseNull();
				return null;
			}
			throwUnexpected(c);
		}
		final Object maker = listMaker(definition);
		c = seek();
		if (c == ']') {
			readPosition++;
			return definition.make(maker);
		}
		while (true) {
			definition.parseItem(maker, parser);
			c = seekAdvance();
			if (c == ']') {
				return definition.make(maker);
			}
			if (c != ',') {
				throwUnexpected(c);
			}
		}
	}

	@Override
	public boolean parseNull() {
		char c = seek();
		if (c == 'n' ) {
				if('u' == advancePeek() && 'l' == advancePeek() && 'l' == advancePeek()) {
					advancePeek();
					return true;
				}
				throw new ModelException("Expected null but found " + describe());
		}
		return false;
	}

	@Override
	public int parseInt() {
		char c = seek();
		int rp = readPosition;
		if (inputLength - rp < 12) {
			return parseIntSlow(c);
		}
		final var buf = input;
		boolean negative = c == '-';
		if (negative) {
			c = buf[++rp];
		}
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

	private int parseIntSlow(char c) {
		boolean negative = c == '-';
		if (negative) {
			c = advancePeek();
		}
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
		char c = seek();
		int rp = readPosition;
		if (inputLength - rp < 21) {
			// slow path for long numbers that may be split across buffers
			return parseLongSlow(c);
		}
		final var buf = input;
		boolean negative = c == '-';
		if (negative) {
			c = buf[++rp];
		}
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

	private long parseLongSlow(char c) {
		boolean negative = c == '-';
		if (negative) {
			c = advancePeek();
		}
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
		if(cas == null) {
			return Float.NaN;
		}
		return (float) FloatingParser.parseNumber(cas.buffer, cas.start, cas.len);
	}

	@Override
	public double parseDouble() {
		var cas = parseString();
		if(cas == null) {
			return Double.NaN;
		}
		return FloatingParser.parseNumber(cas.buffer, cas.start, cas.len);
	}

	@Override
	public boolean parseBoolean() {
		char c = seekAdvance();
		if ('t' == c && 'r' == peekAdvance() && 'u' == peekAdvance() && 'e' == peekAdvance()) {
			return true;
		}
		if ('f' == c && 'a' == peekAdvance() && 'l' == peekAdvance() && 's' == peekAdvance() && 'e' == peekAdvance()) {
			return false;
		}
		throw throwUnexpected(c);
	}

	@Override
	public UUID parseUUID() {
		char c = seekAdvance();
		if (c != '"') {
			throwUnexpected(c);
		}
		int rp = readPosition;
		var buf = input;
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
		final char c = seek();
		if (c == '"') {
			int rp = readPosition + 1;
			int wp = inputLength;
			char[] buf = input;
			int strPos = rp;
			for (; strPos < wp; strPos++) {
				char nc = buf[strPos];
				if (nc == '"') {
					CharArraySequence cas = this.charArraySequence;
					cas.start = rp;
					cas.len = strPos - rp;
					readPosition = ++strPos;
					return cas;
				}
				if (nc == '\\') {
					// pessimistic fallback
					break;
				}
			}
			return parseCharSequence(rp, strPos);
		}
		if (c == 'n') {
			parseNull();
			return null;
		}
		if (c == '-' || ((char) (c - '0')) < 10 || c == 'I' || c == 'N') {
			return parseNumericString();
		}
		throw new ModelException("Expected starting quote " + describe());
	}

	private CharArraySequence parseNumericString() {
		final var buf = input;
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
				if(newLen > overflowBuf.length) {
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

	private CharArraySequence parseCharSequence(int inStart, int inBreak) {
		var output = overflow;
		int outputLength = overflow.length;
		var input = this.input;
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
		char next = seek();
		if (next != '"') {
			throw new ModelException("Expected starting quote " + describe());
		}
		var builder = TemporalType.builder();
		char c = advancePeek();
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
