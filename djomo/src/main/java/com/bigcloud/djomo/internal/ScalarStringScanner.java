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

import java.util.Arrays;

public final class ScalarStringScanner implements StringScanner {
	public static final boolean[] SPECIAL_128 = new boolean[128];
	static {
		Arrays.fill(SPECIAL_128, 0, 32, true);
		SPECIAL_128['"'] = true;
		SPECIAL_128['\\'] = true;
	}

	@Override
	public int indexOfSpecial(char[] buf, int lpos, int len) {
		var spec = SPECIAL_128;
		int target = lpos + len;
		for (; lpos < target; lpos++) {
			char c = buf[lpos];
			if (spec[c & 0x7F] && c < 128) {
				break;
			}
		}
		return lpos;
	}
}
