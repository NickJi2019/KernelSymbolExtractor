/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/lang/ProcessorContextView.java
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

import java.math.BigInteger;
import java.util.List;

/**
 * Defines the interface for an object containing the state
 * of all processor registers relative to a specific address.
 */
public interface ProcessorContextView {

	/**
	 * Get the RegisterValue for the given register.
	 * @param register register to get the value for
	 * @return RegisterValue object containing the value of the register if a value exists,
	 * otherwise null.
	 */
	public RegisterValue getRegisterValue(Register register);

}
