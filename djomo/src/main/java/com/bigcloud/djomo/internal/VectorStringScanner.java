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
	private static final ShortVector V_ZERO = ShortVector.zero(SPECIES);
	private static final ShortVector V_QUOTE = ShortVector.broadcast(SPECIES, (short) '"');
	private static final ShortVector V_SLASH = ShortVector.broadcast(SPECIES, (short) '\\');

	@Override
	public int indexOfSpecial(char[] buf, int lpos, int len) {
		int target = lpos + len;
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
