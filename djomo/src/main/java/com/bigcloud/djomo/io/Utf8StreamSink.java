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
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

import com.bigcloud.djomo.api.CharSink;
import com.bigcloud.djomo.internal.ByteBufferPool;

/**
 * A {@link CharSink} that writes UTF-8 to an {@link OutputStream}.
 *
 * <p>
 * Encoding is strict: unpaired surrogates are substituted with the Unicode
 * replacement character (U+FFFD, encoded in UTF-8 as EF BF BD), the practice of
 * modern high-speed UTF-8 serializers. This guarantees the output stream is
 * strictly valid UTF-8, which the companion {@link Utf8StreamReader} accepts on
 * input. A high surrogate at the end of a chunk is deferred and combined with
 * the start of the next chunk if it is the pair's low half; otherwise it is
 * replaced in order at the start of the next call.
 *
 * <p>
 * The sink's internal UTF-8 buffer is drawn from a shared buffer pool. It is
 * returned to the pool when {@link #close()} completes, so a sink must not be
 * used after closing; repeated calls to {@code close()} are ignored. Closing
 * the sink closes the underlying output stream.
 */
public class Utf8StreamSink implements CharSink {
	private static final int BUF_LEN = 4096;
	private static final int SUPP_OFFSET = 0x10000 - (0xD800 << 10) - 0xDC00;
	private static final long NON_ASCII_MASK = 0xFF80_FF80_FF80_FF80L;
	private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

	private static final ValueLayout.OfLong LONG_UNALIGNED = ValueLayout.JAVA_LONG_UNALIGNED;

	private final byte[] utf8Buffer = ByteBufferPool.acquire();
	private final MemorySegment utf8Seg = MemorySegment.ofArray(utf8Buffer);
	private final OutputStream out;
	char[] buffer;
	private MemorySegment bufSeg;
	int hi = -1;
	private boolean done;

	public Utf8StreamSink(OutputStream out) {
		this.out = out;
	}

	@Override
	public void buffer(char[] buffer) {
		this.buffer = buffer;
		this.bufSeg = buffer != null ? MemorySegment.ofArray(buffer) : null;
	}

	@Override
	public void next(int len) {
		try {
			final var buf = buffer;
			final var ubuf = utf8Buffer;
			if (hi == -1 && len <= ubuf.length && len <= buf.length) {
				int i = 0;
				if (LITTLE_ENDIAN && len >= 8) {
					final var src = bufSeg;
					final var dst = utf8Seg;
					int limit = len & ~7;
					for (; i < limit; i += 8) {
						long byteOffset = (long) i << 1;
						long w0 = src.get(LONG_UNALIGNED, byteOffset);
						long w1 = src.get(LONG_UNALIGNED, byteOffset + 8);
						if (((w0 | w1) & NON_ASCII_MASK) != 0) {
							break;
						}
						// Narrow 8 little-endian UTF-16 chars (w0, w1) into 8 packed ASCII bytes
						long packed0 = w0 & 0x00FF_00FF_00FF_00FFL;
						packed0 = (packed0 | (packed0 >>> 8)) & 0x0000_FFFF_0000_FFFFL;
						packed0 = (packed0 | (packed0 >>> 16)) & 0x0000_0000_FFFF_FFFFL;

						long packed1 = w1 & 0x00FF_00FF_00FF_00FFL;
						packed1 = (packed1 | (packed1 >>> 8)) & 0x0000_FFFF_0000_FFFFL;
						packed1 = (packed1 | (packed1 >>> 16)) & 0x0000_0000_FFFF_FFFFL;

						dst.set(LONG_UNALIGNED, i, packed0 | (packed1 << 32));
					}
				}
				// Scalar tail (remaining 0..7 chars) or exact non-ASCII stop point
				for (; i < len; i++) {
					char c = buf[i];
					if (c > 127) {
						break;
					}
					ubuf[i] = (byte) c;
				}
				if (i == len) {
					if (len > 0) {
						out.write(ubuf, 0, len);
					}
					return;
				}
				drainSlow(buf, ubuf, i, i, len);
				return;
			}
			drainSlow(buf, ubuf, 0, 0, len);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	public void close() {
		if (done) {
			return;
		}
		done = true;
		try {
			if (hi != -1) {
				// The deferred high surrogate never got a low half: U+FFFD.
				try {
					int up = writeReplacement(utf8Buffer, 0);
					out.write(utf8Buffer, 0, up);
				} catch (IOException e) {
					throw new RuntimeException(e);
				}
			}
		} finally {
			// Release the pooled buffer exactly once, even if the flush fails.
			ByteBufferPool.release(utf8Buffer);
		}
		try {
			out.close();
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	private void drainSlow(char[] buf, byte[] ubuf, int cp, int up, int len) throws IOException {
		final var o = out;
		if (hi != -1) {
			if (len == 0) {
				// The deferred high surrogate is flushed by close()
				return;
			}
			int packed = resolveDeferredHigh(buf, ubuf);
			up = packed >>> 16;
			cp = packed & 0xffff;
		}

		while (true) {
			int max = BUF_LEN - up;
			int rem = len - cp;
			if (rem < max) {
				max = rem;
			}
			int limit = cp + max;
			while (cp < limit) {
				char c = buf[cp];
				if (c > 127) {
					break;
				}
				ubuf[up++] = (byte) c;
				cp++;
			}
			if (cp == len) {
				if (up > 0) {
					o.write(ubuf, 0, up);
				}
				break;
			}
			if (up > BUF_LEN - 4) {
				o.write(ubuf, 0, up);
				up = 0;
			}
			if (cp == limit) {
				continue;
			}

			// Re-read the non-ASCII char that broke the inner loop
			int c = buf[cp++];
			if ((c & 0xfffff800) == 0) { // 2 bytes
				ubuf[up++] = (byte) (0xc0 | (c >> 6));
				ubuf[up++] = (byte) (0x80 | (c & 0x3f));
			} else if (c < 0x8000) { // 3 bytes
				up = writeThreeBytes(ubuf, up, c);
			} else if ((c & 0xfc00) == 0xd800 || (c & 0xfc00) == 0xdc00) {
				// Note: a lone low surrogate fails the first two checks below and
				// falls to the replacement branch.
				if ((c & 0xdc00) != 0xdc00 && cp < len && (buf[cp] & 0xfc00) == 0xdc00) {
					// A high surrogate followed by a low surrogate: a real pair.
					up = writeFourBytes(ubuf, up, (c << 10) + buf[cp++] + SUPP_OFFSET);
				} else if ((c & 0xdc00) != 0xdc00 && cp == len) {
					// A high surrogate at the end of a chunk: defer it; the next
					// chunk's leading low surrogate combines with it, or it is
					// replaced with U+FFFD by the next chunk or by close().
					hi = c;
				} else {
					// Lone surrogate (unpaired high, or an unpaired low):
					// substitute U+FFFD so the stream stays strictly valid UTF-8.
					up = writeReplacement(ubuf, up);
				}
			} else {
				up = writeThreeBytes(ubuf, up, c);
			}
		}
	}

	private int resolveDeferredHigh(char[] buf, byte[] ubuf) {
		int c0 = buf[0];
		int up;
		int cp;
		// The deferred unit is always a high surrogate; it combines with a leading
		// low surrogate, otherwise it is substituted with U+FFFD.
		if ((c0 & 0xfc00) == 0xdc00) {
			up = writeFourBytes(ubuf, 0, (hi << 10) + c0 + SUPP_OFFSET);
			cp = 1;
		} else {
			up = writeReplacement(ubuf, 0);
			cp = 0;
		}
		hi = -1;
		return (up << 16) | cp;
	}

	/**
	 * Write the Unicode replacement character U+FFFD as 3 UTF-8 bytes (EF BF BD);
	 * returns the new position.
	 */
	private static int writeReplacement(byte[] ubuf, int up) {
		ubuf[up++] = (byte) 0xEF;
		ubuf[up++] = (byte) 0xBF;
		ubuf[up++] = (byte) 0xBD;
		return up;
	}

	/**
	 * Write one char as 3 UTF-8 bytes; returns the new position.
	 */
	private static int writeThreeBytes(byte[] ubuf, int up, int c) {
		ubuf[up++] = (byte) (0xe0 | (c >> 12));
		ubuf[up++] = (byte) (0x80 | ((c >> 6) & 0x3f));
		ubuf[up++] = (byte) (0x80 | (c & 0x3f));
		return up;
	}

	/**
	 * Write one supplementary codepoint as 4 UTF-8 bytes; returns the new position.
	 */
	private static int writeFourBytes(byte[] ubuf, int up, int c) {
		ubuf[up++] = (byte) (0xf0 | (c >> 18));
		ubuf[up++] = (byte) (0x80 | ((c >> 12) & 0x3f));
		ubuf[up++] = (byte) (0x80 | ((c >> 6) & 0x3f));
		ubuf[up++] = (byte) (0x80 | (c & 0x3f));
		return up;
	}

}
