/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/SpecialAddress.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address;

/**
 * Class used to represent "special addresses"
 */
public class SpecialAddress extends GenericAddress {

	SpecialAddress(String name) {
		super(new GenericAddressSpace(name, 0, 1, AddressSpace.TYPE_NONE, -1), 0);
	}

	public String toString() {
		return addrSpace.getName();
	}

	public String toString(boolean showAddressSpace) {
		return addrSpace.getName();
	}

}
