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

public final class VectorAsciiDecoder implements AsciiDecoder {
	private static final VectorSpecies<Byte> B_SPECIES = ByteVector.SPECIES_PREFERRED;
	private static final VectorSpecies<Short> S_SPECIES = ShortVector.SPECIES_PREFERRED;
	private static final int STEP = B_SPECIES.length();       // 16 on NEON
	private static final int STEP2 = STEP * 2;                // 32 on NEON
	private static final int S_STEP = S_SPECIES.length();     // 8 on NEON
	private static final ByteVector V_ZERO = ByteVector.zero(B_SPECIES);

	@Override
	public int decodeAscii(byte[] ubuf, int uOff, char[] cbuf, int cOff, int len) {
		int i = 0;

		// 1. 32-byte unrolled loop (1 anyTrue() check per 32 bytes)
		int limit2 = len - STEP2;
		for (; i <= limit2; i += STEP2) {
			ByteVector v0 = ByteVector.fromArray(B_SPECIES, ubuf, uOff + i);
			ByteVector v1 = ByteVector.fromArray(B_SPECIES, ubuf, uOff + i + STEP);

			if (v0.or(v1).lt(V_ZERO).anyTrue()) {
				break;
			}

			ShortVector s0 = (ShortVector) v0.convertShape(VectorOperators.B2S, S_SPECIES, 0);
			ShortVector s1 = (ShortVector) v0.convertShape(VectorOperators.B2S, S_SPECIES, 1);
			ShortVector s2 = (ShortVector) v1.convertShape(VectorOperators.B2S, S_SPECIES, 0);
			ShortVector s3 = (ShortVector) v1.convertShape(VectorOperators.B2S, S_SPECIES, 1);

			s0.intoCharArray(cbuf, cOff + i);
			s1.intoCharArray(cbuf, cOff + i + S_STEP);
			s2.intoCharArray(cbuf, cOff + i + STEP);
			s3.intoCharArray(cbuf, cOff + i + STEP + S_STEP);
		}

		// 2. 16-byte step (handles remaining 16..31 bytes or clean first half of a 32-byte break)
		int limit = len - STEP;
		for (; i <= limit; i += STEP) {
			ByteVector v = ByteVector.fromArray(B_SPECIES, ubuf, uOff + i);
			if (v.lt(V_ZERO).anyTrue()) {
				break;
			}
			ShortVector s0 = (ShortVector) v.convertShape(VectorOperators.B2S, S_SPECIES, 0);
			ShortVector s1 = (ShortVector) v.convertShape(VectorOperators.B2S, S_SPECIES, 1);
			s0.intoCharArray(cbuf, cOff + i);
			s1.intoCharArray(cbuf, cOff + i + S_STEP);
		}

		// 3. Scalar tail (remaining 0..15 bytes or exact non-ASCII stop point)
		for (; i < len; i++) {
			byte b = ubuf[uOff + i];
			if (b < 0) {
				break;
			}
			cbuf[cOff + i] = (char) b;
		}
		return i;
	}
}

