/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/Generic/src/main/java/generic/stl/Pair.java
 * Modified for KSE: private namespace and standalone runtime source subset.
 * REVIEWED: YES
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.generic.stl;

public class Pair<T1, T2> {
	public final T1 first;
	public final T2 second;

	public Pair(T1 key, T2 value) {
		this.first = key;
		this.second = value;
	}

	public String toString() {
		return "<" + first + "," + second + ">";
	}

	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + ((first == null) ? 0 : first.hashCode());
		result = prime * result + ((second == null) ? 0 : second.hashCode());
		return result;
	}

	public boolean equals(Object obj) {
		if (this == obj) {
			return true;
		}
		if (obj == null) {
			return false;
		}
		if (getClass() != obj.getClass()) {
			return false;
		}
		@SuppressWarnings("unchecked")
		Pair<T1, T2> other = (Pair<T1, T2>) obj;

		if (!java.util.Objects.equals(first, other.first)) {
			return false;
		}

		return java.util.Objects.equals(second, other.second);
	}
}
