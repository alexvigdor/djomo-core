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
import java.nio.charset.MalformedInputException;

import com.bigcloud.djomo.internal.AsciiDecoder;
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
	private static final AsciiDecoder DECODER = AsciiDecoder.INSTANCE;

	private final byte[] utf8Buffer;
	final InputStream stream;
	private boolean pooled;
	private boolean eof;


	int pointer = 0;
	int limit = 0;
	int leftoverCode;
	int remaining;
	int seqLen;
	int trail = -1;

	public Utf8StreamReader(InputStream stream) {
		this.stream = stream;
		this.utf8Buffer = ByteBufferPool.acquire();
		this.pooled = true;
	}

	public Utf8StreamReader(byte[] data) {
		this.stream = null;
		this.utf8Buffer = data;
		this.limit = data.length;
		this.pooled = false;
	}

	private void releaseBuffer() {
		if (pooled) {
			pooled = false;
			ByteBufferPool.release(utf8Buffer);
		}
	}

	// CPD-OFF
	@Override
	public int read(char[] cbuf, int off, int len) throws IOException {
		if(len == 0) {
			return 0;
		}
		final byte[] ubuf = utf8Buffer;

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

			// 2a. Vectorized / SWAR + scalar tail ASCII fast path
			int ascii = DECODER.decodeAscii(ubuf, p, cbuf, off, max);
			if (ascii > 0) {
				p += ascii;
				off += ascii;
				wrote += ascii;
				if (ascii == max) {
					continue;
				}
				max -= ascii;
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
