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
 * A node in the live path of a document being parsed or visited, i.e. the
 * chain of object members and list items from the document root to the
 * current position.
 *
 * <p>
 * Path filters ({@code PathParser}, {@code PathVisitor}) maintain the current
 * element of this chain while streaming, and match it against the
 * {@link PathQuery JSONPath queries} they were configured with.
 * </p>
 *
 * @author Alex Vigdor
 *
 */
public interface PathElement {
	/**
	 * @return the parent of this element, or {@code null} if this is the
	 *         document root
	 */
	PathElement getParent();
}
