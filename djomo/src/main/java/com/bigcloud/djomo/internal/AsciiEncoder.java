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
public interface AsciiEncoder {
	/**
	 * Encodes a contiguous run of ASCII chars from {@code buf[cOff .. cOff + len)}
	 * into {@code ubuf[bOff .. bOff + len)}, stopping at the first non-ASCII char
	 * (&gt; 127) or when {@code len} chars have been encoded.
	 *
	 * @return the number of ASCII chars encoded (0 .. len)
	 */
	int encodeAscii(char[] buf, int cOff, byte[] ubuf, int bOff, int len);

	AsciiEncoder INSTANCE = createEncoder();

	private static AsciiEncoder createEncoder() {
		var optVec = ModuleLayer.boot().findModule("jdk.incubator.vector");
		if (optVec.isPresent()) {
			try {
				Module self = AsciiEncoder.class.getModule();
				if (self.isNamed()) {
					self.addReads(optVec.get());
				}
				Class<?> cls = Class.forName("com.bigcloud.djomo.internal.VectorAsciiEncoder");
				return (AsciiEncoder) cls.getDeclaredConstructor().newInstance();
			} catch (Throwable ignored) {
				// Fall back to SWAR encoder
			}
		}
		return new SwarAsciiEncoder();
	}
}
