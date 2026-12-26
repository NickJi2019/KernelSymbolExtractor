/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/Generic/src/main/java/ghidra/util/LittleEndianDataConverter.java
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

import java.math.BigInteger;
import java.util.Objects;

/**
 *
 * Helper class to convert a byte array to a Java primitive in Little endian
 * order, and to convert a primitive to a byte array.
 */

public class LittleEndianDataConverter implements DataConverter {
	public static final LittleEndianDataConverter INSTANCE = new LittleEndianDataConverter();

	private static final long serialVersionUID = 1L;

	/**
	 * Don't use this constructor to create new instances of this class.  Use the static {@link #INSTANCE} instead
	 * or {@link DataConverter#getInstance(boolean)}
	 */
	public LittleEndianDataConverter() {
		// empty
	}

}
