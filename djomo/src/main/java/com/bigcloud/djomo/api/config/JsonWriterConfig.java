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
package com.bigcloud.djomo.api.config;

import java.util.Arrays;

import com.bigcloud.djomo.api.NanOutputPolicy;
import com.bigcloud.djomo.api.VisitorFilterFactory;

/**
 * Writer-side configuration for write operations: the NaN output policy and the
 * set of {@link com.bigcloud.djomo.api.VisitorFilterFactory} instances applied
 * to all writes.  Filters configured here run before filters passed ad-hoc as
 * varargs to write methods.
 */
public class JsonWriterConfig {
	private final NanOutputPolicy nanOutputPolicy;
	private final VisitorFilterFactory[] visitorFilters;

	public JsonWriterConfig(NanOutputPolicy nanOutputPolicy, VisitorFilterFactory... visitorFilters) {
		this.nanOutputPolicy = nanOutputPolicy;
		this.visitorFilters = visitorFilters == null ? new VisitorFilterFactory[0]
				: Arrays.copyOf(visitorFilters, visitorFilters.length);
	}

	public VisitorFilterFactory[] mergeVisitorFilters(VisitorFilterFactory... visitorFilters) {
		int nvfl;
		if (visitorFilters == null || (nvfl = visitorFilters.length) == 0) {
			return getVisitorFilters();
		}
		var tvfl = this.visitorFilters.length;
		if (tvfl == 0) {
			return visitorFilters;
		}
		var len = tvfl + nvfl;
		var rval = Arrays.copyOf(this.visitorFilters, len);
		System.arraycopy(visitorFilters, 0, rval, tvfl, nvfl);
		return rval;
	}

	public VisitorFilterFactory[] getVisitorFilters() {
		var vf = this.visitorFilters;
		var vfl = vf.length;
		if (vfl == 0) {
			return vf;
		}
		return Arrays.copyOf(vf, vfl);
	}

	public NanOutputPolicy getNanOutputPolicy() {
		return nanOutputPolicy;
	}
}
