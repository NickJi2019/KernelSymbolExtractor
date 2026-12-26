/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/DefaultAddressFactory.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.SpaceNames;

import java.util.ArrayList;
import java.util.HashMap;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.datastruct.IntObjectHashtable;

/**
 * Keeps track of all the Address spaces in the program and provides
 * methods for parsing address strings.
 */
public class DefaultAddressFactory implements AddressFactory {
	private AddressSpace defaultSpace;
	private AddressSpace constantSpace;
	private AddressSpace uniqueSpace;
	private IntObjectHashtable<AddressSpace> spaceLookup;
	private AddressSet memoryAddressSet;
	private AddressSpace registerSpace;

	private HashMap<String, AddressSpace> spaceNameTable;

	private ArrayList<AddressSpace> spaces;

	DefaultAddressFactory() {
		this(new AddressSpace[0], null);
	}

	/**
	 * Constructs a new DefaultAddressFactory with the given spaces and default space.
	 * @param addrSpaces the set of addressSpaces to manage
	 * @param defaultSpace the space to use as the default space. The default space should
	 * be one of the spaces provided in the addrSpaces array.
	 */
	public DefaultAddressFactory(AddressSpace[] addrSpaces, AddressSpace defaultSpace) {
		memoryAddressSet = new AddressSet();
		spaces = new ArrayList<>(addrSpaces.length);
		spaceLookup = new IntObjectHashtable<>();
		spaceNameTable = new HashMap<>();

		for (AddressSpace space : addrSpaces) {
			checkReservedSpace(space);
			spaces.add(space);

			if (space.equals(defaultSpace)) {
				this.defaultSpace = space;
			}
			spaceNameTable.put(space.getName(), space);
			spaceLookup.put(space.getSpaceID(), space);
			if (space.getType() == AddressSpace.TYPE_CONSTANT) {
				constantSpace = space;
			}
			else if (space.getType() == AddressSpace.TYPE_UNIQUE) {
				uniqueSpace = space;
			}
			else if (space.getType() == AddressSpace.TYPE_REGISTER) {
				if (registerSpace != null || !space.getName().equalsIgnoreCase("register")) {
					// Ghidra address encoding only handles a single register space
					throw new IllegalArgumentException(
						"Ghidra can only support a single Register space named 'register'");
				}
				registerSpace = space;
			}
			// build up an address set for all possible "real" addresses
			if (space.isMemorySpace()) {
				memoryAddressSet.addRange(space.getMinAddress(), space.getMaxAddress());
			}
		}

		if (hasMultipleMemorySpaces()) {
			AddressSpace[] physSpaces = this.getPhysicalSpaces();
			for (AddressSpace sp : physSpaces) {
				if (sp instanceof AbstractAddressSpace) {
					((AbstractAddressSpace) sp).setShowSpaceName(true);
				}
			}
		}
		if (this.defaultSpace == null) {
			if (defaultSpace != null) {
				throw new IllegalArgumentException("Specified default space not in array");
			}
			this.defaultSpace = spaces.get(0);
		}
		if (registerSpace == null) {
			registerSpace = AddressSpace.DEFAULT_REGISTER_SPACE;
		}
	}

	private void checkReservedSpace(AddressSpace space) {
		checkReservedVariable(space);
		checkReservedJoin(space);
		checkReservedExternal(space);
		checkReservedStack(space);
	}

	private void checkReservedVariable(AddressSpace space) {
		if (space.getType() == AddressSpace.TYPE_VARIABLE ||
			space.getName().equalsIgnoreCase(AddressSpace.VARIABLE_SPACE.getName())) {
			throw new IllegalArgumentException("Variable space should not be specified");
		}
	}

	private void checkReservedJoin(AddressSpace space) {
		if (space.getType() == AddressSpace.TYPE_JOIN ||
			space.getName().equals(SpaceNames.JOIN_SPACE_NAME)) {
			throw new IllegalArgumentException("Join space should not be specified");
		}
	}

	private void checkReservedExternal(AddressSpace space) {
		if (space.getType() == AddressSpace.TYPE_EXTERNAL ||
			space.getName().equalsIgnoreCase(AddressSpace.EXTERNAL_SPACE.getName())) {
			throw new IllegalArgumentException("External space should not be specified");
		}
	}

	private void checkReservedStack(AddressSpace space) {
		if (space.getType() == AddressSpace.TYPE_STACK ||
			space.getName().equalsIgnoreCase(SpaceNames.STACK_SPACE_NAME)) {
			throw new IllegalArgumentException("Stack space should not be specified");
		}
	}

	public AddressSpace[] getAllAddressSpaces() {
		AddressSpace[] allSpaces = new AddressSpace[spaces.size()];
		spaces.toArray(allSpaces);
		return allSpaces;
	}

	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof DefaultAddressFactory)) {
			return false;
		}
		DefaultAddressFactory factory = (DefaultAddressFactory) o;

		if (spaces.size() != factory.spaces.size()) {
			return false;
		}
		for (AddressSpace space : spaces) {
			if (!factory.spaces.contains(space)) {
				return false;
			}
		}
		return true;
	}

	public AddressSpace[] getPhysicalSpaces() {
		ArrayList<AddressSpace> physicalSpaces = new ArrayList<>();
		for (AddressSpace space : spaces) {
			if (space.isMemorySpace()) {
				physicalSpaces.add(space);
			}
		}

		AddressSpace[] ret = new AddressSpace[physicalSpaces.size()];
		physicalSpaces.toArray(ret);
		return ret;
	}

	public AddressSpace getConstantSpace() {
		return constantSpace;
	}

	public AddressSpace getUniqueSpace() {
		return uniqueSpace;
	}

	public AddressSpace getStackSpace() {
		throw new UnsupportedOperationException(
			"Use program's address factory to obtain compiler specified stack space");
	}

	public boolean hasMultipleMemorySpaces() {
		return getPhysicalSpaces().length > 1;
	}
}
