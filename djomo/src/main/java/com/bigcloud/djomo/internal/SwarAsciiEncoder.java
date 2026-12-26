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

public final class SwarAsciiEncoder implements AsciiEncoder {
	private static final long NON_ASCII_MASK = 0xFF80_FF80_FF80_FF80L;
	private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
	private static final ValueLayout.OfLong LONG_UNALIGNED = ValueLayout.JAVA_LONG_UNALIGNED;

	@Override
	public int encodeAscii(char[] buf, int cOff, byte[] ubuf, int bOff, int len) {
		int i = 0;
		if (LITTLE_ENDIAN && len >= 8) {
			MemorySegment src = MemorySegment.ofArray(buf);
			MemorySegment dst = MemorySegment.ofArray(ubuf);
			int limit = len - 8;
			for (; i <= limit; i += 8) {
				long srcByteOff = (long) (cOff + i) << 1;
				long w0 = src.get(LONG_UNALIGNED, srcByteOff);
				long w1 = src.get(LONG_UNALIGNED, srcByteOff + 8);
				if (((w0 | w1) & NON_ASCII_MASK) != 0) {
					break;
				}
				long packed0 = w0 & 0x00FF_00FF_00FF_00FFL;
				packed0 = (packed0 | (packed0 >>> 8)) & 0x0000_FFFF_0000_FFFFL;
				packed0 = (packed0 | (packed0 >>> 16)) & 0x0000_0000_FFFF_FFFFL;

				long packed1 = w1 & 0x00FF_00FF_00FF_00FFL;
				packed1 = (packed1 | (packed1 >>> 8)) & 0x0000_FFFF_0000_FFFFL;
				packed1 = (packed1 | (packed1 >>> 16)) & 0x0000_0000_FFFF_FFFFL;

				dst.set(LONG_UNALIGNED, (long) (bOff + i), packed0 | (packed1 << 32));
			}
		}
		for (; i < len; i++) {
			char c = buf[cOff + i];
			if (c > 127) {
				break;
			}
			ubuf[bOff + i] = (byte) c;
		}
		return i;
	}
}
