/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/ConstructState.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh;

import java.util.ArrayList;
import java.util.List;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.generic.hash.SimpleCRC32;

public class ConstructState {
	private Constructor ct;
	private List<ConstructState> resolvedStates = new ArrayList<>();
	private ConstructState parent;
	private int length;		// Length of this instantiation of the constructor
	private int offset;		// Absolute offset (from start of instruction)

	public ConstructState(ConstructState parent) {
		this.parent = parent;
		if (parent != null) {
			parent.addSubState(this);
		}
	}

	public ConstructState getSubState(int index) {
		return resolvedStates.get(index);
	}

	void addSubState(ConstructState opState) {
		resolvedStates.add(opState);
	}

	public ConstructState getParent() {
		return parent;
	}

	public int hashCode() {
		// returns statistically unique value
		return computeHashCode(0x56c93c59);
	}

	private int computeHashCode(int hashcode) {
		if (ct == null) {
			return hashcode;
		}
		int id = ct.getId();
		// Uses a Cyclic Redundancy Check (CRC32) as hash
		hashcode = SimpleCRC32.crc32tab[(hashcode ^ (id >> 8)) & 0xff] ^ (hashcode >> 8);
		hashcode = SimpleCRC32.crc32tab[(hashcode ^ id) & 0xff] ^ (hashcode >> 8);

		for (ConstructState subState : resolvedStates) {
			hashcode = subState.computeHashCode(hashcode);
		}

		return hashcode;
	}

	public Constructor getConstructor() {
		return ct;
	}

	void setConstructor(Constructor constructor) {
		ct = constructor;
	}

	public int getLength() {
		return length;
	}

	void setLength(int length) {
		this.length = length;
	}

	public int getOffset() {
		return offset;
	}

	void setOffset(int off) {
		this.offset = off;
	}

}
