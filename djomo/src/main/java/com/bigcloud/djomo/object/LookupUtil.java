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
package com.bigcloud.djomo.object;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Member;
import java.lang.reflect.Modifier;

final class LookupUtil {
	private static final MethodHandles.Lookup DJOMO_LOOKUP = MethodHandles.lookup();

	private LookupUtil() {
	}

	/**
	 * Resolves a Lookup capable of accessing private/package-private members of
	 * targetClass (used by LambdaMetafactory and VarHandle). Does not require
	 * ORIGINAL privilege.
	 */
	static MethodHandles.Lookup privateLookup(MethodHandles.Lookup callerLookup, Class<?> targetClass)
			throws IllegalAccessException {
		Module callerModule = LookupUtil.class.getModule();
		Module targetModule = targetClass.getModule();
		if (callerModule.isNamed() && callerModule != targetModule) {
			callerModule.addReads(targetModule);
		}
		if (callerLookup != null && callerLookup.lookupClass() == targetClass
				&& callerLookup.hasFullPrivilegeAccess()) {
			return callerLookup;
		}
		return MethodHandles.privateLookupIn(targetClass, callerLookup != null ? callerLookup : DJOMO_LOOKUP);
	}

	/**
	 * Resolves a Lookup with full privilege access (ORIGINAL) for
	 * defineHiddenClass. Returns null if hidden class generation is not permitted
	 * for this target.
	 */
	static MethodHandles.Lookup defineLookup(
			MethodHandles.Lookup callerLookup, Class<?> sourceClass, Class<?> destClass, Member... members) {
		if (callerLookup != null && callerLookup.lookupClass() == sourceClass
				&& sourceClass == destClass && callerLookup.hasFullPrivilegeAccess()) {
			return callerLookup;
		}
		if (!isAccessibleClass(sourceClass) || (destClass != sourceClass && !isAccessibleClass(destClass))) {
			return null;
		}
		for (Member m : members) {
			if (m != null && !Modifier.isPublic(m.getModifiers())) {
				return null;
			}
		}
		return DJOMO_LOOKUP;
	}

	private static boolean isAccessibleClass(Class<?> cls) {
		if (!Modifier.isPublic(cls.getModifiers())) {
			return false;
		}
		Module callerModule = LookupUtil.class.getModule();
		Module targetModule = cls.getModule();
		if (callerModule.isNamed() && callerModule != targetModule) {
			if (!targetModule.isExported(cls.getPackageName(), callerModule)) {
				return false;
			}
			callerModule.addReads(targetModule);
		}
		return true;
	}

}
