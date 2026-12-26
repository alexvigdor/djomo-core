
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
package com.bigcloud.djomo.internal;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

public final class SwarAsciiDecoder implements AsciiDecoder {
	private static final ValueLayout.OfLong LONG_LE =
			ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

	@Override
	public int decodeAscii(byte[] ubuf, int uOff, char[] cbuf, int cOff, int len) {
		int i = 0;
		if (len >= 8) {
			MemorySegment uSeg = MemorySegment.ofArray(ubuf);
			MemorySegment cSeg = MemorySegment.ofArray(cbuf);
			int limit16 = len - 16;
			for (; i <= limit16; i += 16) {
				long w0 = uSeg.get(LONG_LE, uOff + i);
				long w1 = uSeg.get(LONG_LE, uOff + i + 8L);
				if (((w0 | w1) & 0x8080808080808080L) != 0L) {
					break;
				}
				long outOff = (long) (cOff + i) << 1;
				cSeg.set(LONG_LE, outOff, unpackLo(w0));
				cSeg.set(LONG_LE, outOff + 8L, unpackHi(w0));
				cSeg.set(LONG_LE, outOff + 16L, unpackLo(w1));
				cSeg.set(LONG_LE, outOff + 24L, unpackHi(w1));
			}
			if (len - i >= 8) {
				long w = uSeg.get(LONG_LE, uOff + i);
				if ((w & 0x8080808080808080L) == 0L) {
					long outOff = (long) (cOff + i) << 1;
					cSeg.set(LONG_LE, outOff, unpackLo(w));
					cSeg.set(LONG_LE, outOff + 8L, unpackHi(w));
					i += 8;
				}
			}
		}
		for (; i < len; i++) {
			byte b = ubuf[uOff + i];
			if (b < 0) {
				break;
			}
			cbuf[cOff + i] = (char) b;
		}
		return i;
	}

	private static long unpackLo(long w) {
		long x = w & 0x00000000FFFFFFFFL;
		x = (x | (x << 16)) & 0x0000FFFF0000FFFFL;
		return (x | (x << 8)) & 0x00FF00FF00FF00FFL;
	}

	private static long unpackHi(long w) {
		long x = w >>> 32;
		x = (x | (x << 16)) & 0x0000FFFF0000FFFFL;
		return (x | (x << 8)) & 0x00FF00FF00FF00FFL;
	}
}
