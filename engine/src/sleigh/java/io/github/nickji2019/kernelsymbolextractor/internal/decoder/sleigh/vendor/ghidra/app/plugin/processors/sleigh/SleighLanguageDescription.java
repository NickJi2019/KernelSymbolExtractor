/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/SleighLanguageDescription.java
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

import java.util.*;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.*;

/**
 * Class for holding Language identifiers
 */
public class SleighLanguageDescription extends BasicLanguageDescription {

	 // defs file
	 // the manual index file
	 // sla, slaspec file

	private Map<String, Integer> truncatedSpaceMap;

	/**
	 * Construct a new language description
	 * @param id the name of the language
	 * @param description language description text
	 * @param processor processor name/family
	 * @param endian data endianess
	 * @param instructionEndian instruction endianess
	 * @param size processor size
	 * @param variant processor variant name
	 * @param version the major version of the language.
	 * @param minorVersion minor version of language
	 * @param deprecated true if this language should only be used for existing programs.
	 * @param spaceTruncations address space truncations (or null)
	 * @param compilerSpecDescriptions one or more compiler spec descriptions
	 * @param externalNames collection of external tools' names for the language
	 */
	public SleighLanguageDescription(LanguageID id, String description, Processor processor,
			Endian endian, Endian instructionEndian, int size, String variant, int version,
			int minorVersion, boolean deprecated, Map<String, Integer> spaceTruncations,

			Map<String, List<String>> externalNames) {
		super(id, processor, endian, instructionEndian, size, variant, description, version,
			minorVersion, deprecated, externalNames);
		this.truncatedSpaceMap = spaceTruncations;
	}

	/**
	 * @return set of address space names which have been identified for truncation
	 */
	public Set<String> getTruncatedSpaceNames() {
		if (truncatedSpaceMap == null) {
			return Set.of();
		}
		return truncatedSpaceMap.keySet();
	}

	/**
	 * Get the truncated space size for the specified address space
	 * @param spaceName address space name
	 * @return truncated space size in bytes
	 * @throws NoSuchElementException
	 */
	public int getTruncatedSpaceSize(String spaceName) throws NoSuchElementException {
		if (truncatedSpaceMap == null) {
			throw new NoSuchElementException();
		}
		return truncatedSpaceMap.get(spaceName);
	}

	/**
	 * Get the specification (.pspec) file (if it exists)
	 *
	 * @return specification file (.pspec)
	 */

}
