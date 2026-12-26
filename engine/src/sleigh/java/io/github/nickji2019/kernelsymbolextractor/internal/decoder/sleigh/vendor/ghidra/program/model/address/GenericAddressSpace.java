/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/GenericAddressSpace.java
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
 * Generic implementation of the AddressSpace interface.
 */
public class GenericAddressSpace extends AbstractAddressSpace {

	private final String name;

	/**
	 * Constructs a new GenericAddress space with the given name, bit size, type
	 * and unique value.
	 *
	 * @param name
	 *            the name of the space.
	 * @param size
	 *            the number of bits required to represent the largest address
	 *            the space.
	 * @param type
	 *            the type of the space
	 * @param unique
	 *            the unique id for this space.
	 */
	public GenericAddressSpace(String name, int size, int type, int unique) {
		this(name, size, 1, type, unique);
	}

	/**
	 * Constructs a new GenericAddress space with the given name, bit size, type
	 * and unique value.
	 *
	 * @param name
	 *            the name of the space.
	 * @param size
	 *            the number of bits required to represent the largest address
	 *            the space.
	 * @param unitSize
	 *            number of bytes contained at each addressable location (1, 2,
	 *            4 or 8)
	 * @param type
	 *            the type of the space
	 * @param unique
	 *            the unique id for this space.
	 */
	public GenericAddressSpace(String name, int size, int unitSize, int type, int unique) {
		super(size, unitSize, type, unique);
		this.name = name;
	}

	int computeHashCode() {
		return name.hashCode() ^ getType();
	}

	public final String getName() {
		return name;
	}

	public Address getAddress(long offset) throws AddressOutOfBoundsException {
		return new GenericAddress(this, offset);
	}

	protected Address getUncheckedAddress(long offset) {
		return new GenericAddress(offset, this);
	}

}
