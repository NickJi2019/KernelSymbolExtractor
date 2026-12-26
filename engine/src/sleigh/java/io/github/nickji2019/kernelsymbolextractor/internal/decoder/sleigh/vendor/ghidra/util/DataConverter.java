/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/Generic/src/main/java/ghidra/util/DataConverter.java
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

import java.io.Serializable;
import java.math.BigInteger;

/**
 * Stateless helper classes with static singleton instances that contain methods to convert
 * Java numeric types to and from their raw form in a byte array.
 */
public interface DataConverter extends Serializable {

	/**
	 * Returns the endianness of this DataConverter instance.
	 *
	 * @return boolean flag, true means big-endian
	 */
	default boolean isBigEndian() {
		return this instanceof BigEndianDataConverter;
	}

	//-------------------------------------------------------------------------------

	//-------------------------------------------------------------------------------

	//--------------------------------------------------------------------------------

}
