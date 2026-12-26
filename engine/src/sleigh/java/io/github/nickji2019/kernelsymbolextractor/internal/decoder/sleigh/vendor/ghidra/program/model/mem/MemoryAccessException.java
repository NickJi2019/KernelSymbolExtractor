/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/mem/MemoryAccessException.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.exception.UsrException;
/**
 * <p>An MemoryAccessException indicates that the attempted
 * memory access is not permitted.  (i.e. Readable/Writeable)</p>
 *
 * @version 1999-03-31
 */
public class MemoryAccessException extends UsrException
{
    /**
	 * <p>Constructs an MemoryAccessException with no detail message.
	 */
    public MemoryAccessException() {
        super();
    }

    /**
	 * <p>Constructs an MemoryAccessException with the specified
	 * detail message.
	 *
	 * @param message The message.
	 */
    public MemoryAccessException(String message) {
        super(message);
    }

} // MemoryAccessException
