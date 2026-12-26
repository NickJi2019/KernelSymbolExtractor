/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/listing/FlowOverride.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.listing;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.symbol.FlowType;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.symbol.RefType;

public enum FlowOverride {

	// New instances may be appended but not inserted in the list below!!

	/**
	 * No flow override has been established
	 */
	NONE,

	/**
	 * Override the primary CALL or RETURN with a suitable JUMP operation.
	 * <pre>{@literal
	 *   Pcode mapping:
	 *      CALL -> BRANCH
	 *      CALLIND -> BRANCHIND
	 *      RETURN -> BRANCHIND
	 * }</pre>
	 */
	BRANCH,

	/**
	 * Override the primary BRANCH or RETURN with a suitable CALL operation.
	 * <pre>{@literal
	 * 	 Pcode mapping:
	 * 		BRANCH -> CALL
	 *      BRANCHIND -> CALLIND
	 *      CBRANCH <addr>,<cond> -> (complex mapping)
	 *          tmp = BOOL_NEGATE <cond>
	 *      	CBRANCH <label>,tmp
	 *          CALL <addr>
	 *        <label>
	 *      RETURN -> CALLIND
	 * }</pre>
	 */
	CALL,

	/**
	 * Override the primary BRANCH, CALL, or RETURN with a suitable CALL/RETURN operation
	 * <pre>{@literal
	 * 	 Pcode mapping:
	 * 		BRANCH -> CALL/RETURN
	 *      BRANCHIND -> CALLIND/RETURN
	 *      CBRANCH <addr>,<cond> -> (complex mapping)
	 *          tmp = BOOL_NEGATE <cond>
	 *      	CBRANCH <label>,tmp
	 *          CALL <addr>
	 *          RETURN 0
	 *        <label>
	 *      CALL -> CALL/RETURN
	 *      CALLIND -> CALLIND/RETURN
	 *      RETURN -> CALLIND/RETURN
	 * }</pre>
	 */
	CALL_RETURN,

	/**
	 * Override the primary BRANCH or CALL with a suitable RETURN operation.
	 * <pre>{@literal
	 *   Pcode mapping:
	 *      BRANCH <addr>  -> (complex mapping)
	 *          tmp = COPY &<addr>
	 *          RETURN tmp
	 *      BRANCHIND -> RETURN
	 *      CBRANCH <addr>,<cond>  -> (complex mapping)
	 *      	tmp = BOOL_NEGATE <cond>
	 *      	CBRANCH <label>,tmp
	 *          tmp2 = COPY &<addr>
	 *          RETURN tmp2
	 *        <label>
	 *      CALL <addr>    -> (complex mapping)
	 *          tmp = COPY &<addr>
	 *          RETURN tmp
	 *      CALLIND -> RETURN
	 * }</pre>
	 */
	RETURN;

}
