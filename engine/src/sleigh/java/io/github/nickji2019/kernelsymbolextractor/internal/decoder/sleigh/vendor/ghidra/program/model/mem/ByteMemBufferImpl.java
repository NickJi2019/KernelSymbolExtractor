/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/mem/ByteMemBufferImpl.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem;

import java.math.BigInteger;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.GhidraDataConverter;

/**
 * Byte buffer limited to the bytes supplied during construction.
 */
public class ByteMemBufferImpl implements MemBuffer {

	private final GhidraDataConverter converter;
	private byte[] bytes;
	private Address addr;

	/**
	 * Construct a ByteMemBufferImpl object
	 * @param addr the address to associate with the bytes
	 * @param bytes the data that normally would be coming from memory.
	 * @param isBigEndian true for BigEndian, false for LittleEndian.
	 */
	public ByteMemBufferImpl(Address addr, byte[] bytes, boolean isBigEndian) {
		this.addr = addr;
        this.bytes = bytes;
        this.converter = GhidraDataConverter.getInstance(isBigEndian);
	}

	public Address getAddress() {
		return addr;
	}

	public int getBytes(byte[] b, int offset) {
		if (offset < 0 || offset >= bytes.length) {
			return 0;
		}
		int len = Math.min(b.length, bytes.length - offset);
		System.arraycopy(bytes, offset, b, 0, len);
		return len;
	}

	public boolean isBigEndian() {
		return converter.isBigEndian();
	}

}
