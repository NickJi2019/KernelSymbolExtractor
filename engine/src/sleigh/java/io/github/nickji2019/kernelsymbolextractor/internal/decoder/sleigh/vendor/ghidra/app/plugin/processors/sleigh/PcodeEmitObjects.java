/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/PcodeEmitObjects.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.InstructionContext;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.*;

public class PcodeEmitObjects extends PcodeEmit {

	private ArrayList<PcodeOp> oplist;
	private ArrayList<Integer> labelref = null;

	/**
	 * @param walk state of the ParserContext from which to generate p-code
	 * @param ictx is the InstructionContext used to resolve delayslot and crossbuild directives
	 * @param fallOffset default instruction fall offset (i.e., instruction length including delay slotted instructions)
	 * @param override required if pcode overrides are to be utilized
	 */
	public PcodeEmitObjects(ParserWalker walk, InstructionContext ictx, int fallOffset) {
		super(walk, ictx, fallOffset);
		oplist = new ArrayList<>();
	}

	public PcodeOp[] getPcodeOp() {
		PcodeOp[] retop = new PcodeOp[oplist.size()];
		oplist.toArray(retop);
		return retop;
	}

	/* (non-Javadoc)
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.PcodeEmit#resolveRelatives()
	 */

	public void resolveRelatives() {
		if (labelref == null) {
			return;
		}
		for (Integer opindex : labelref) {
			PcodeOp op = oplist.get(opindex);
			Varnode vn = op.getInput(0);
			int labelid = (int) vn.getOffset();
			if ((labelid >= labeldef.size()) || (labeldef.get(labelid) == null)) {
				throw new SleighException("Reference to non-existant sleigh label");
			}
			long res = (long) labeldef.get(labelid) - (long) opindex;
			if (vn.getSize() < 8) {
				long mask = -1;
				mask >>>= (8 - vn.getSize()) * 8;
				res &= mask;
			}
			AddressSpace spc = vn.getAddress().getAddressSpace();
			vn = new Varnode(spc.getAddress(res), vn.getSize());
			op.setInput(vn, 0);
		}
	}

	/* (non-Javadoc)
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.PcodeEmit#addLabelRef()
	 */

	void addLabelRef() {
		if (labelref == null) {
			labelref = new ArrayList<>();
		}
		labelref.add(numOps);
	}

	/* (non-Javadoc)
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.PcodeEmit#dump(io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address, int, io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.VarnodeData[], int, io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.VarnodeData)
	 */

	void dump(Address instrAddr, int opcode, VarnodeData[] in, int isize, VarnodeData out) {
		io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.support.RuntimeFault.beforeEmit(oplist.size());
		int updatedOpcode = opcode;
		Varnode outvn;
		if (out != null) {
			outvn = new Varnode(out.space.getAddress(out.offset), out.size);
		}
		else {
			outvn = null;
		}
		if (opcode == PcodeOp.CALLOTHER && updatedOpcode == PcodeOp.CALL) {
			isize = 1;  //CALLOTHER_CALL_OVERRIDE, ignore inputs other than call dest
		}
		Varnode[] invn = new Varnode[isize];
		for (int i = 0; i < isize; ++i) {
			invn[i] = new Varnode(in[i].space.getAddress(in[i].offset), in[i].size);
		}
		PcodeOp op = new PcodeOp(instrAddr, oplist.size(), updatedOpcode, invn, outvn);
		oplist.add(op);
	}

}
