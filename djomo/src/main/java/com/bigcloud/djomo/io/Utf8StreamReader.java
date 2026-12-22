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
package com.bigcloud.djomo.io;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.charset.MalformedInputException;

import com.bigcloud.djomo.internal.ByteBufferPool;

/**
 * A {@link Reader} over a UTF-8 byte source.
 *
 * <p>Decoding is strict: malformed input throws {@link MalformedInputException}
 * (an {@link IOException}) rather than fabricating characters. Malformed means, per
 * well-formed UTF-8 (RFC 3629): overlong encodings, surrogate codepoints (U+D800-
 * U+DFFF) encoded as UTF-8, orphan continuation bytes, invalid lead bytes (0xF8-0xFF),
 * codepoints above U+10FFFF, and multi-byte sequences truncated at EOF
 * (see {@code Utf8StreamReaderMalformedTest} for the pinned behavior).
 *
 * <p>{@link #read(char[], int, int)} requires at least one destination slot and never
 * returns 0 for len &gt; 0: it pulls from the underlying stream until it can deliver at
 * least one character or reaches EOF (-1).
 *
 * <p>Closing the reader closes the underlying byte stream when it was constructed over
 * one, and returns the pooled buffer, so a reader cannot leak its stream or buffer.
 */
public class Utf8StreamReader extends Reader {
	private static final ValueLayout.OfLong LONG_LE =
			ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

	private final byte[] utf8Buffer;
	private final MemorySegment ubufSeg;
	final InputStream stream;
	private boolean pooled;
	private boolean eof;

	private char[] lastCbuf;
	private MemorySegment cbufSeg;

	int pointer = 0;
	int limit = 0;
	int leftoverCode;
	int remaining;
	int seqLen;
	int trail = -1;

	public Utf8StreamReader(InputStream stream) {
		this.stream = stream;
		this.utf8Buffer = ByteBufferPool.acquire();
		this.ubufSeg = MemorySegment.ofArray(utf8Buffer);
		this.pooled = true;
	}

	public Utf8StreamReader(byte[] data) {
		this.stream = null;
		this.utf8Buffer = data;
		this.ubufSeg = MemorySegment.ofArray(data);
		this.limit = data.length;
		this.pooled = false;
	}

	private void releaseBuffer() {
		if (pooled) {
			pooled = false;
			ByteBufferPool.release(utf8Buffer);
		}
	}

	private static long unpackLo(long w) {
		// Spread 4 ascii bytes b0..b3 (the low 32 bits of w, little-endian, b0 at offset 0)
		// into char lanes: [b0, 0, b1, 0, b2, 0, b3, 0]
		long x = w & 0x00000000FFFFFFFFL;
		x = (x | (x << 16)) & 0x0000FFFF0000FFFFL;
		return (x | (x << 8)) & 0x00FF00FF00FF00FFL;
	}

	private static long unpackHi(long w) {
		// Spread 4 ascii bytes b4..b7 (the high 32 bits of w, little-endian, b4 at offset 4)
		// into char lanes: [b4, 0, b5, 0, b6, 0, b7, 0]
		long x = w >>> 32;
		x = (x | (x << 16)) & 0x0000FFFF0000FFFFL;
		return (x | (x << 8)) & 0x00FF00FF00FF00FFL;
	}
	// CPD-OFF
	@Override
	public int read(char[] cbuf, int off, int len) throws IOException {
		if(len == 0) {
			return 0;
		}
		final byte[] ubuf = utf8Buffer;
		final MemorySegment uSeg = ubufSeg;
		final MemorySegment cSeg = (cbuf == lastCbuf) ? cbufSeg : (cbufSeg = MemorySegment.ofArray(lastCbuf = cbuf));

		int p = pointer;
		int lim = limit;
		int wrote = 0;

		if (trail != -1) {
			cbuf[off++] = (char) trail;
			trail = -1;
			wrote++;
		}
		if (p == lim) {
			if (stream == null || eof) {
				if (remaining > 0) {
					// A multi-byte sequence truncated at EOF is malformed, not dropped.
					throw new MalformedInputException(seqLen - remaining);
				}
				return wrote > 0 ? wrote : -1;
			}
			lim = stream.read(ubuf);
			if (lim == -1) {
				eof = true;
				releaseBuffer();
				if (remaining > 0) {
					throw new MalformedInputException(seqLen - remaining);
				}
				return wrote > 0 ? wrote : -1;
			}
			p = 0;
		}

		int code = leftoverCode;
		int rem = remaining;
		// seqLen tracks the in-flight sequence length (2, 3, or 4) while rem > 0

		// 1. Drain any multi-byte character split across the previous read() boundary
		if (rem > 0) {
			for (; rem > 0 && p < lim; rem--) {
				byte b = ubuf[p++];
				if ((b & 0xC0) != 0x80) {
					throw new MalformedInputException(1);
				}
				code = (code << 6) | (b & 0x3F);
			}
			if (rem == 0) {
				validateCodePoint(code, seqLen);
				if (code > 0xFFFF) {
					cbuf[off++] = (char) (0xD800 - (0x10000 >> 10) + (code >> 10));
					wrote++;
					if (wrote == len) {
						trail = 0xDC00 + (code & 0x3FF);
						pointer = p;
						limit = lim;
						remaining = 0;
						return wrote;
					}
					cbuf[off++] = (char) (0xDC00 + (code & 0x3FF));
					wrote++;
				} else {
					cbuf[off++] = (char) code;
					wrote++;
				}
			} else {
				leftoverCode = code;
				pointer = p;
				limit = lim;
				remaining = rem;
				if(wrote == 0) {
					return read(cbuf, off, len);
				}
				return wrote;
			}
		}

		// 2. Main loop: 16-byte SWAR ASCII + inline 2-byte/3-byte UTF-8 fast paths
		while (wrote < len && p < lim) {
			int max = Math.min(len - wrote, lim - p);

			// 2a. 16-byte unrolled SWAR ASCII fast path
			if (max >= 16) {
				long uOff = p;
				long cOff = (long) off << 1;
				long uEnd16 = p + (max & ~15);

				while (uOff < uEnd16) {
					long w0 = uSeg.get(LONG_LE, uOff);
					long w1 = uSeg.get(LONG_LE, uOff + 8L);
					if (((w0 | w1) & 0x8080808080808080L) != 0L) {
						break;
					}
					cSeg.set(LONG_LE, cOff, unpackLo(w0));
					cSeg.set(LONG_LE, cOff + 8L, unpackHi(w0));
					cSeg.set(LONG_LE, cOff + 16L, unpackLo(w1));
					cSeg.set(LONG_LE, cOff + 24L, unpackHi(w1));
					uOff += 16L;
					cOff += 32L;
				}

				int consumed = (int) (uOff - p);
				p += consumed;
				off += consumed;
				wrote += consumed;
				max -= consumed;
			}

			// 2b. Single 8-byte SWAR tail check (catches remaining 8..15 bytes or the clean half of a 16-byte break)
			if (max >= 8) {
				long w = uSeg.get(LONG_LE, p);
				if ((w & 0x8080808080808080L) == 0L) {
					long cOff = (long) off << 1;
					cSeg.set(LONG_LE, cOff, unpackLo(w));
					cSeg.set(LONG_LE, cOff + 8L, unpackHi(w));
					p += 8;
					off += 8;
					wrote += 8;
					max -= 8;
				}
			}

			// 2c. Scalar ASCII & inline multi-byte fast path
			int end = p + max;
			while (p < end) {
				byte c = ubuf[p++];
				if (c >= 0) {
					cbuf[off++] = (char) c;
					wrote++;
					continue;
				}

				// Multi-byte lead byte encountered:
				if ((c & 0xE0) == 0xC0) {
					// 2-byte sequence; C0/C1 leads are overlong encodings of ASCII
					if ((c & 0x06) == 0) {
						throw new MalformedInputException(1);
					}
					// decode inline if 1 more byte is available in buffer
					if (p < lim) {
						int b1 = ubuf[p++];
						if ((b1 & 0xC0) != 0x80) {
							throw new MalformedInputException(2);
						}
						cbuf[off++] = (char) (((c & 0x1F) << 6) | (b1 & 0x3F));
						wrote++;
						// If we consumed beyond `end` (which happens when `len - wrote` was the tight bound),
						// `p < end` will naturally terminate on the next check!
						continue;
					}
					code = c & 0x1F;
					rem = 1;
					seqLen = 2;
					break;
				} else if ((c & 0xF0) == 0xE0) {
					// 3-byte sequence: decode inline if 2 more bytes are available in buffer
					if (p + 1 < lim) {
						int b1 = ubuf[p];
						int b2 = ubuf[p + 1];
						if ((b1 & 0xC0) != 0x80 || (b2 & 0xC0) != 0x80) {
							throw new MalformedInputException(3);
						}
						p += 2;
						int cp = ((c & 0x0F) << 12) | ((b1 & 0x3F) << 6) | (b2 & 0x3F);
						// Reject overlong (E0 80-9F) and surrogate-window (ED A0-BF) forms
						if (cp < 0x800 || (cp >= 0xD800 && cp <= 0xDFFF)) {
							throw new MalformedInputException(3);
						}
						cbuf[off++] = (char) cp;
						wrote++;
						continue;
					}
					code = c & 0x0F;
					rem = 2;
					seqLen = 3;
					break;
				} else if ((c & 0xF8) == 0xF0) {
					// 4-byte sequence: handle via split-safe fallback
					code = c & 0x07;
					rem = 3;
					seqLen = 4;
					break;
				} else {
					// Orphan continuation byte (0x80-0xBF) or invalid lead byte (0xF8-0xFF)
					throw new MalformedInputException(1);
				}
			}

			// If we broke out due to a boundary-split multi-byte sequence, finish draining what's left in `ubuf`
			if (rem > 0) {
				for (; rem > 0 && p < lim; rem--) {
					byte b = ubuf[p++];
					if ((b & 0xC0) != 0x80) {
						throw new MalformedInputException(1);
					}
					code = (code << 6) | (b & 0x3F);
				}
				if (rem == 0) {
					validateCodePoint(code, seqLen);
					if (code > 0xFFFF) {
						cbuf[off++] = (char) (0xD800 - (0x10000 >> 10) + (code >> 10));
						wrote++;
						if (wrote == len) {
							trail = 0xDC00 + (code & 0x3FF);
						} else {
							cbuf[off++] = (char) (0xDC00 + (code & 0x3FF));
							wrote++;
						}
					} else {
						cbuf[off++] = (char) code;
						wrote++;
					}
				} else {
					leftoverCode = code;
				}
				break;
			}
		}
		pointer = p;
		limit = lim;
		remaining = rem;
		if(wrote == 0) {
			return read(cbuf, off, len);
		}
		return wrote;
	}
	// CPD-ON

	/**
	 * Validates a fully decoded codepoint against well-formed UTF-8 (RFC 3629): no
	 * overlong encodings, no surrogate codepoints, nothing above U+10FFFF.
	 */
	private static void validateCodePoint(int code, int seqLen) throws MalformedInputException {
		boolean malformed;
		if (seqLen == 2) {
			malformed = code < 0x80;
		} else if (seqLen == 3) {
			malformed = code < 0x800 || (code >= 0xD800 && code <= 0xDFFF);
		} else {
			malformed = code < 0x10000 || code > 0x10FFFF;
		}
		if (malformed) {
			throw new MalformedInputException(seqLen);
		}
	}

	@Override
	public void close() throws IOException {
		// Return the pooled buffer even when the stream has not reached EOF (the usual case
		// for a reader positioned past the end of the document), and invalidate any pending
		// window so a read after close can never touch a buffer that may already have been
		// re-acquired by another reader.  Close the underlying byte stream as well, so the
		// reader cannot leak it.
		releaseBuffer();
		eof = true;
		pointer = limit;
		remaining = 0;
		leftoverCode = 0;
		seqLen = 0;
		trail = -1;
		if (stream != null) {
			stream.close();
		}
	}
}
