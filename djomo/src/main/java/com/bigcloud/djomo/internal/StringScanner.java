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

@FunctionalInterface
public interface StringScanner {
	/**
	 * Scans buf[lpos .. lpos + len) for the first JSON special character (&lt; 0x20,
	 * '"', or '\\').
	 *
	 * @return index of the first special character, or lpos + len if none found
	 */
	int indexOfSpecial(char[] buf, int lpos, int len);

	StringScanner INSTANCE = createScanner();

	private static StringScanner createScanner() {
		var optVec = ModuleLayer.boot().findModule("jdk.incubator.vector");
		if (optVec.isPresent()) {
			try {
				Module self = StringScanner.class.getModule();
				if (self.isNamed()) {
					self.addReads(optVec.get());
				}
				Class<?> cls = Class.forName("com.bigcloud.djomo.internal.VectorStringScanner");
				return (StringScanner) cls.getDeclaredConstructor().newInstance();
			} catch (Throwable ignored) {
				// Fall back to scalar scanner if Vector API cannot be read or initialized
			}
		}
		return new ScalarStringScanner();
	}
}