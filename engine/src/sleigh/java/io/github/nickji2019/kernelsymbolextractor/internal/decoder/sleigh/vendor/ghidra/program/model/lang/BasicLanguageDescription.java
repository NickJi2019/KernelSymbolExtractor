/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/lang/BasicLanguageDescription.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang;

import java.util.*;

public class BasicLanguageDescription implements LanguageDescription {
	private final LanguageID languageId;
	private final Processor processor;
	private final Endian endian;
	private final Endian instructionEndian;
	private final int size;
	private final String variant;
	private final String description;
	private final int version;
	private final int minorVersion;
	private final boolean deprecated;
	private final Map<String, List<String>> externalNames;

	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + ((languageId == null) ? 0 : languageId.hashCode());
		return result;
	}

	public boolean equals(Object obj) {
		if (this == obj)
			return true;
		if (obj == null)
			return false;
		if (!(obj instanceof LanguageDescription))
			return false;
		final LanguageDescription other = (LanguageDescription) obj;
		if (languageId == null) {
			return other.getLanguageID() == null;
		}
		return languageId.equals(other.getLanguageID());
	}

	public BasicLanguageDescription(LanguageID id, Processor processor, Endian endian,
			Endian instructionEndian, int size, String variant, String description, int version,
			int minorVersion, boolean deprecated,
			Map<String, List<String>> externalNames) {

		this.description = description;
		this.endian = endian;
		this.minorVersion = minorVersion;
		this.version = version;
		this.processor = processor;
		this.size = size;
		this.variant = variant;
		this.deprecated = deprecated;
		this.languageId = id;
		this.instructionEndian = instructionEndian;

		this.externalNames = externalNames;
	}

	public Endian getEndian() {
		return endian;
	}

	public Endian getInstructionEndian() {
		return instructionEndian;
	}

	public LanguageID getLanguageID() {
		return languageId;
	}

	public String toString() {
		StringBuilder sb = new StringBuilder();
		sb.append(processor);
		sb.append("/");
		sb.append(endian);
		sb.append("/");
		sb.append(size);
		sb.append("/");
		sb.append(variant);
		return sb.toString();
	}

}
