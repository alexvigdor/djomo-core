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

import jdk.incubator.vector.ByteVector;
import jdk.incubator.vector.ShortVector;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

public final class VectorAsciiEncoder implements AsciiEncoder {
	private static final VectorSpecies<Short> S_SPECIES = ShortVector.SPECIES_PREFERRED;
	private static final VectorSpecies<Byte> B_SPECIES = ByteVector.SPECIES_PREFERRED;
	private static final int S_STEP = S_SPECIES.length(); // 8 on NEON
	private static final int STEP = S_STEP * 2;           // 16 chars
	private static final int STEP2 = STEP * 2;            // 32 chars
	private static final ShortVector V_HIGH_MASK = ShortVector.broadcast(S_SPECIES, (short) 0xFF80);
	private static final ShortVector V_ZERO = ShortVector.zero(S_SPECIES);

	@Override
	public int encodeAscii(char[] buf, int cOff, byte[] ubuf, int bOff, int len) {
		int i = 0;

		// 1. 32-char unrolled loop (1 allTrue() check per 32 chars)
		int limit2 = len - STEP2;
		for (; i <= limit2; i += STEP2) {
			ShortVector v0 = ShortVector.fromCharArray(S_SPECIES, buf, cOff + i);
			ShortVector v1 = ShortVector.fromCharArray(S_SPECIES, buf, cOff + i + S_STEP);
			ShortVector v2 = ShortVector.fromCharArray(S_SPECIES, buf, cOff + i + STEP);
			ShortVector v3 = ShortVector.fromCharArray(S_SPECIES, buf, cOff + i + STEP + S_STEP);

			if (!v0.or(v1).or(v2).or(v3).and(V_HIGH_MASK).eq(V_ZERO).allTrue()) {
				break;
			}

			ByteVector b0 = (ByteVector) v0.convertShape(VectorOperators.S2B, B_SPECIES, 0);
			ByteVector b1 = (ByteVector) v1.convertShape(VectorOperators.S2B, B_SPECIES, -1);
			b0.or(b1).intoArray(ubuf, bOff + i);

			ByteVector b2 = (ByteVector) v2.convertShape(VectorOperators.S2B, B_SPECIES, 0);
			ByteVector b3 = (ByteVector) v3.convertShape(VectorOperators.S2B, B_SPECIES, -1);
			b2.or(b3).intoArray(ubuf, bOff + i + STEP);
		}

		// 2. 16-char step (handles remaining 16..31 chars or clean first half of a 32-char break)
		int limit = len - STEP;
		for (; i <= limit; i += STEP) {
			ShortVector v0 = ShortVector.fromCharArray(S_SPECIES, buf, cOff + i);
			ShortVector v1 = ShortVector.fromCharArray(S_SPECIES, buf, cOff + i + S_STEP);

			if (!v0.or(v1).and(V_HIGH_MASK).eq(V_ZERO).allTrue()) {
				break;
			}

			ByteVector b0 = (ByteVector) v0.convertShape(VectorOperators.S2B, B_SPECIES, 0);
			ByteVector b1 = (ByteVector) v1.convertShape(VectorOperators.S2B, B_SPECIES, -1);
			b0.or(b1).intoArray(ubuf, bOff + i);
		}

		// 3. Scalar tail (remaining 0..15 chars or exact non-ASCII stop point)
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

