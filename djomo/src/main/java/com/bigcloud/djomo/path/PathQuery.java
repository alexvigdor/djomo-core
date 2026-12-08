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
package com.bigcloud.djomo.path;

/**
 * A parsed JSONPath query (RFC 9535) over the subset of the standard
 * supported by djomo:
 * 
 * <ul>
 * <li>the root identifier {@code $}, which is required</li>
 * <li>child segments: {@code .name}, {@code .*}, {@code [name]},
 * {@code [index]}, {@code [start : end : step]} and unions of selectors
 * {@code [s1, s2, …]}</li>
 * <li>descendant segments: {@code ..name}, {@code ..*} and
 * {@code ..[s1, s2, …]}</li>
 * </ul>
 * 
 * <p>
 * Quoted names use the standard's string-literal rules, including Unicode
 * escape sequences (a backslash, {@code u}, and four hex digits) and
 * surrogate pairs. Names are matched by exact Unicode identity.
 * </p>
 * 
 * <p>
 * Not supported (rejected with a {@link PathException} at parse time):
 * filter expressions ( {@code [?…]} ), function expressions, negative
 * indices and slice parameters, and the non-standard {@code **} segment.
 * </p>
 * 
 * <p>
 * Queries are matched against the live path maintained by path filters
 * ({@link com.bigcloud.djomo.filter.parsers.PathParser},
 * {@link com.bigcloud.djomo.filter.visitors.PathVisitor}) in a single
 * allocation-free pass walking from the current element to the root, so
 * they are suitable for per-field and per-item evaluation during
 * streaming parse and write operations.
 * </p>
 * 
 * <p>
 * {@code toString()} renders the canonical form of the query: the
 * member-name shorthand where the standard allows it, otherwise bracketed
 * selection, e.g. {@code $["a"]} renders as {@code $.a} and
 * {@code $["a b"]} unchanged.
 * </p>
 * 
 * @author Alex Vigdor
 *
 */
public final class PathQuery {

	/**
	 * The maximum number of segments in a query. Segment state is tracked in
	 * a single {@code long} bitset, so a query cannot have more than 63
	 * segments.
	 */
	public static final int MAX_SEGMENTS = 63;

	private final PathSegment[] segments;
	private final long childMask;
	private final long descMask;

	PathQuery(PathSegment[] segments) {
		if (segments.length > MAX_SEGMENTS) {
			throw new PathException("(unparsed query)", segments.length,
					"too many segments (max " + MAX_SEGMENTS + ")");
		}
		this.segments = segments;
		long cm = 0, dm = 0;
		for (int i = 0; i < segments.length; i++) {
			if (segments[i].kind() == PathSegment.Kind.CHILD) {
				cm |= 1L << i;
			} else {
				dm |= 1L << i;
			}
		}
		this.childMask = cm;
		this.descMask = dm;
	}

	/**
	 * Parse the given JSONPath query string, failing fast with a
	 * {@link PathException} if it is not in the supported subset.
	 * 
	 * @param path the query to parse, e.g. {@code $.a..b[*]}
	 * @return the parsed query
	 */
	public static PathQuery parse(CharSequence path) {
		return new PathQueryParser(path).parse();
	}

	/**
	 * @return the segments of this query, in order
	 */
	public PathSegment[] segments() {
		return segments;
	}

	/**
	 * @return the number of segments in this query (zero for a bare
	 * {@code $} query)
	 */
	public int size() {
		return segments.length;
	}

	/**
	 * Test whether this query selects the given path element.
	 * 
	 * <p>
	 * The element is treated as the current node in the document (an object
	 * member by its name, or an array item by its index) and the query is
	 * matched against the chain of elements from that node back to the
	 * document root, per the standard's selection semantics for the
	 * supported subset. The walk is allocation-free and only depends on the
	 * element chain, never on document size, so it can be invoked on every
	 * field and item event during a forward pass.
	 * </p>
	 * 
	 * @param tail the current path element, i.e. the tail of the live path
	 * @return true if the query selects the node represented by the element
	 */
	public boolean matches(PathElement tail) {
		int n = segments.length;
		if (tail instanceof RootElement) {
			return n == 0;
		}
		if (n == 0) {
			return false;
		}
		long s = 1L << n;
		long r = 0;
		PathElement x = tail;
		while (x.getParent() != null) {
			long e = selects(x);
			long et = e & (s >>> 1);
			r |= et;
			s = (et & childMask) | (r & descMask);
			if (s == 0 && r == 0) {
				return false;
			}
			x = x.getParent();
		}
		return (s & 1L) != 0L;
	}

	/**
	 * Compute the mask of segments of this query whose selectors select the
	 * given element.
	 * 
	 * @param x the element to test
	 * @return a bitset with bit i set for each segment i that selects x
	 */
	private long selects(PathElement x) {
		long e = 0;
		for (int i = 0; i < segments.length; i++) {
			for (Selector selector : segments[i].selectors()) {
				if (selector.selects(x)) {
					e |= 1L << i;
					break;
				}
			}
		}
		return e;
	}

	@Override
	public String toString() {
		if (segments.length == 0) {
			return "$";
		}
		StringBuilder sb = new StringBuilder("$");
		for (PathSegment segment : segments) {
			sb.append(segment);
		}
		return sb.toString();
	}

}
