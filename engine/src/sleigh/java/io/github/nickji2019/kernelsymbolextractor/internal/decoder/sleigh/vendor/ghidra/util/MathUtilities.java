/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/Generic/src/main/java/ghidra/util/MathUtilities.java
 * Modified for KSE: private namespace and standalone runtime source subset.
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util;

import java.util.Comparator;

public class MathUtilities {

	/**
	 * Perform unsigned division. Provides proper handling of all 64-bit unsigned values.
	 *
	 * @param numerator unsigned numerator
	 * @param denominator positive divisor
	 * @return result of unsigned division
	 * @throws IllegalArgumentException if negative denominator is specified
	 */
	public static long unsignedDivide(long numerator, long denominator) {
		if (denominator < 0) {
			throw new IllegalArgumentException("denomintor too big");
		}
		if (numerator >= 0) {
			return numerator / denominator;
		}
		// handle negative numerator value
		long numeratorDiv2 = numerator >>> 1;
		long result = (numeratorDiv2 / denominator) << 1;
		long remainder = (numeratorDiv2 % denominator) << 1;
		remainder += (numerator & 1);
		if (remainder >= denominator) {
			++result;
		}
		return result;
	}

}
