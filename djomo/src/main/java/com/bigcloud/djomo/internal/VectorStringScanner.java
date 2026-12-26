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

import jdk.incubator.vector.ShortVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

public final class VectorStringScanner implements StringScanner {
	private static final VectorSpecies<Short> SPECIES = ShortVector.SPECIES_PREFERRED;
	private static final int STEP = SPECIES.length();
	private static final int STEP2 = STEP * 2;
	private static final ShortVector V_ZERO = ShortVector.zero(SPECIES);
	private static final ShortVector V_QUOTE = ShortVector.broadcast(SPECIES, (short) '"');
	private static final ShortVector V_SLASH = ShortVector.broadcast(SPECIES, (short) '\\');

	@Override
	public int indexOfSpecial(char[] buf, int lpos, int len) {
		int target = lpos + len;
		// 1. 16-char double-wide loop (1 anyTrue() reduction per 16 chars)
		int vecLimit2 = target - STEP2;
		for (; lpos <= vecLimit2; lpos += STEP2) {
			ShortVector v0 = ShortVector.fromCharArray(SPECIES, buf, lpos);
			ShortVector v1 = ShortVector.fromCharArray(SPECIES, buf, lpos + STEP);

			VectorMask<Short> m0 = v0.lanewise(VectorOperators.LSHR, 5).eq(V_ZERO)
					.or(v0.eq(V_QUOTE))
					.or(v0.eq(V_SLASH));
			VectorMask<Short> m1 = v1.lanewise(VectorOperators.LSHR, 5).eq(V_ZERO)
					.or(v1.eq(V_QUOTE))
					.or(v1.eq(V_SLASH));

			if (m0.or(m1).anyTrue()) {
				return m0.anyTrue() ? lpos + m0.firstTrue() : lpos + STEP + m1.firstTrue();
			}
		}

		// 2. Single-vector step for remaining 8..15 chars
		int vecLimit = target - STEP;
		for (; lpos <= vecLimit; lpos += STEP) {
			ShortVector v = ShortVector.fromCharArray(SPECIES, buf, lpos);
			VectorMask<Short> m = v.lanewise(VectorOperators.LSHR, 5).eq(V_ZERO)
					.or(v.eq(V_QUOTE))
					.or(v.eq(V_SLASH));
			if (m.anyTrue()) {
				return lpos + m.firstTrue();
			}
		}

		// 3. Scalar tail for remaining 0..7 chars
		var spec = ScalarStringScanner.SPECIAL_128;
		for (; lpos < target; lpos++) {
			char c = buf[lpos];
			if (spec[c & 0x7F] && c < 128) {
				break;
			}
		}
		return lpos;
	}
}
