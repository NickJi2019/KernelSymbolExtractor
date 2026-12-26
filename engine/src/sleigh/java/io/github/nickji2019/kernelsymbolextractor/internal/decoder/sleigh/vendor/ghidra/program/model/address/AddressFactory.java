/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/AddressFactory.java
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

public interface AddressFactory {

	/**
	 * Returns an array of all address spaces, including analysis spaces.
	 * @return an array of all the address spaces.
	 */
	public AddressSpace[] getAllAddressSpaces();

	/**
	 * {@return the "constant" address space.}
	 */
	public AddressSpace getConstantSpace();

	/**
	 * {@return the "unique" address space.}
	 */
	public AddressSpace getUniqueSpace();

	/**
	 * {@return the "stack" address space.}
	 */
	public AddressSpace getStackSpace();

}
