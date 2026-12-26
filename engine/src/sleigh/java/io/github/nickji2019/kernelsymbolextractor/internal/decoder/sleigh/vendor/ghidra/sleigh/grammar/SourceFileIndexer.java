/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/sleigh/grammar/SourceFileIndexer.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.sleigh.grammar;

import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.pcode.utils.SlaFormat.*;

import java.io.IOException;

import java.util.HashMap;
import java.util.Map;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.*;

/**
 * This class is used to index source files in a SLEIGH language module.
 * The SLEIGH compiler records the index of the source file for a constructor rather
 * than the file name.  This is an optimization to avoid repeating the file name in
 * the .sla files.
 */
public class SourceFileIndexer {

	private final Map<String, Integer> filenameToIndex = new HashMap<>();
    private final Map<Integer, String> indexToFilename = new HashMap<>();
	private int leastUnusedIndex;

	/**
	 * Creates a {code SourceFileIndexer} object with an empty index.
	 */
	public SourceFileIndexer() {

		leastUnusedIndex = 0;
	}

	/**
	 * Returns the file name at a given index
	 * @param index index
	 * @return file name or {@code null} if there is no file with that index
	 */
	public String getFileName(Integer index) {
		return indexToFilename.get(index);
	}

	/**
	 * Decode an index from a stream
	 * @param decoder is the stream
	 * @throws DecoderException for errors in the encoding
	 */
	public void decode(Decoder decoder) throws DecoderException {
		int elem = decoder.openElement(ELEM_SOURCEFILES);
		while (decoder.peekElement() == ELEM_SOURCEFILE.id()) {
			decoder.openElement();
			String filename = decoder.readString(ATTRIB_NAME);
			int index = (int) decoder.readSignedInteger(ATTRIB_INDEX);
			String owner = indexToFilename.get(index);
            if (owner != null && !owner.equals(filename)) throw new IllegalArgumentException("Duplicate source index");
            Integer previous = filenameToIndex.put(filename, index);
            if (previous != null && previous != index) indexToFilename.remove(previous);
            indexToFilename.put(index, filename);
			decoder.closeElement(ELEM_SOURCEFILE.id());
		}
		decoder.closeElement(elem);
	}

}
