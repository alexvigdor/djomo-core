/*******************************************************************************
 * Copyright 2022 Alex Vigdor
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
package com.bigcloud.djomo.path;

/**
 * A live path node for a list item, tracked by its zero-based index.
 *
 * @author Alex Vigdor
 *
 */
public class ListElement implements PathElement {
	final PathElement parent;
	int index;

	public ListElement(PathElement parent) {
		this.parent = parent;
	}
	@Override
	public PathElement getParent() {
		return parent;
	}

	public void setIndex(int index) {
		this.index = index;
	}
	
	public void increment() {
		index++;
	}

	@Override
	public String toString() {
		return "ListElement [index=" + index + ", parent=" + parent + "]";
	}
}
