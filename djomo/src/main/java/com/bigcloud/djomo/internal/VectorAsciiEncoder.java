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
	private static final int S_STEP = S_SPECIES.length();
	private static final int STEP = S_STEP * 2;
	private static final ShortVector V_HIGH_MASK = ShortVector.broadcast(S_SPECIES, (short) 0xFF80);
	private static final ShortVector V_ZERO = ShortVector.zero(S_SPECIES);

	@Override
	public int encodeAscii(char[] buf, int cOff, byte[] ubuf, int bOff, int len) {
		int i = 0;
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
