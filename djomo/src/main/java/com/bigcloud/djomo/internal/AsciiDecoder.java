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
public interface AsciiDecoder {
	/**
	 * Decodes a contiguous run of ASCII bytes from {@code ubuf[uOff .. uOff + len)}
	 * into {@code cbuf[cOff .. cOff + len)}, stopping at the first non-ASCII byte
	 * (&lt; 0) or when {@code len} bytes have been decoded.
	 *
	 * @return the number of ASCII bytes decoded (0 .. len)
	 */
	int decodeAscii(byte[] ubuf, int uOff, char[] cbuf, int cOff, int len);

	AsciiDecoder INSTANCE = createDecoder();

	private static AsciiDecoder createDecoder() {
		var optVec = ModuleLayer.boot().findModule("jdk.incubator.vector");
		if (optVec.isPresent()) {
			try {
				Module self = AsciiDecoder.class.getModule();
				if (self.isNamed()) {
					self.addReads(optVec.get());
				}
				Class<?> cls = Class.forName("com.bigcloud.djomo.internal.VectorAsciiDecoder");
				return (AsciiDecoder) cls.getDeclaredConstructor().newInstance();
			} catch (Throwable ignored) {
				// Fall back to SWAR decoder
			}
		}
		return new SwarAsciiDecoder();
	}
}
