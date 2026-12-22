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
package com.bigcloud.djomo.test;

/**
 * Top-level record fixture for {@link ObjectModelGeneratorCacheStressTest}:
 * mixed primitive and reference components, so the generated strongly typed
 * maker's primitive mask path is exercised. Top-level on purpose - redefined
 * in foreign class loaders by the same-binary-name stress test, where a
 * nested class's InnerClasses attribute would make the redefinition
 * inconsistent (IncompatibleClassChangeError on getSimpleName) and silently
 * divert the generator into its fallback path.
 */
public record CacheProbeRecord(String a, int b, String c) {
}