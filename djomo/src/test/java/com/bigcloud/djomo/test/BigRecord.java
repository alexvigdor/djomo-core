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
 * A record with 100 components: c0..c69 are int primitives and c70..c99 are
 * String references. The 70 primitives span three 32-bit mask words in the
 * generated strongly typed record maker, exercising the word boundaries at
 * bits 31/32 and 63/64. Used by RecordModelEdgeTest.
 */
public record BigRecord(
    int c0, int c1, int c2, int c3, int c4,
    int c5, int c6, int c7, int c8, int c9,
    int c10, int c11, int c12, int c13, int c14,
    int c15, int c16, int c17, int c18, int c19,
    int c20, int c21, int c22, int c23, int c24,
    int c25, int c26, int c27, int c28, int c29,
    int c30, int c31, int c32, int c33, int c34,
    int c35, int c36, int c37, int c38, int c39,
    int c40, int c41, int c42, int c43, int c44,
    int c45, int c46, int c47, int c48, int c49,
    int c50, int c51, int c52, int c53, int c54,
    int c55, int c56, int c57, int c58, int c59,
    int c60, int c61, int c62, int c63, int c64,
    int c65, int c66, int c67, int c68, int c69,
    String c70, String c71, String c72, String c73, String c74,
    String c75, String c76, String c77, String c78, String c79,
    String c80, String c81, String c82, String c83, String c84,
    String c85, String c86, String c87, String c88, String c89,
    String c90, String c91, String c92, String c93, String c94,
    String c95, String c96, String c97, String c98, String c99) {
}
