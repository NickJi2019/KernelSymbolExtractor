#include <jni.h>
#include <capstone/capstone.h>
#include <capstone/arm64.h>
#include <cstdint>
#include <new>

namespace {
struct DecoderState {
    csh handle;
    cs_insn* instruction;
};

// Private JNI wire format. Every numeric Capstone value is mapped before leaving this file.
int mnemonic(unsigned int id, arm64_cc condition) {
    switch (id) {
        case ARM64_INS_MRS: return 1;
        case ARM64_INS_BL: return 2;
        case ARM64_INS_STP: return 3;
        case ARM64_INS_SUB: return 4;
        case ARM64_INS_ADD: return 5;
        case ARM64_INS_CMP: return 6;
        case ARM64_INS_ADRP: return 7;
        case ARM64_INS_LDR: return 8;
        case ARM64_INS_STR: return 9;
        case ARM64_INS_STLR: return 10;
        case ARM64_INS_MOV: return 11;
        case ARM64_INS_B:
            return condition == ARM64_CC_INVALID || condition == ARM64_CC_AL ||
                    condition == ARM64_CC_NV ? 12 : 13;
        case ARM64_INS_CBZ: return 14;
        case ARM64_INS_CBNZ: return 15;
        case ARM64_INS_TBZ: return 16;
        case ARM64_INS_TBNZ: return 17;
        case ARM64_INS_BR: return 18;
        case ARM64_INS_BLR: return 19;
        case ARM64_INS_RET: return 20;
        case ARM64_INS_CASA: return 21;
        case ARM64_INS_STSET: return 22;
        case ARM64_INS_STCLR: return 23;
        case ARM64_INS_MOVZ: return 24;
        case ARM64_INS_MOVN: return 25;
        case ARM64_INS_MOVK: return 26;
        case ARM64_INS_PACIASP: return 27;
        case ARM64_INS_AUTIASP: return 28;
        case ARM64_INS_BRK: return 29;
        case ARM64_INS_PRFM: return 30;
        case ARM64_INS_LDXR: return 31;
        case ARM64_INS_STXR: return 32;
        case ARM64_INS_DMB: return 33;
        case ARM64_INS_LDP: return 34;
        case ARM64_INS_BICS: return 35;
        case ARM64_INS_ORR: return 36;
        case ARM64_INS_STLXR: return 37;
        case ARM64_INS_LDRSW: return 38;
        case ARM64_INS_AND: return 39;
        case ARM64_INS_BTI: return 40;
        case ARM64_INS_LDAR: return 41;
        default: return 0;
    }
}

bool direct_target_mnemonic(int id) {
    return id == 2 || (id >= 12 && id <= 17);
}

// number | (width == X64 ? 32 : 0) | (SP ? 64 : ZR ? 128 : 0)
int reg(arm64_reg value) {
    if (value >= ARM64_REG_W0 && value <= ARM64_REG_W30) return value - ARM64_REG_W0;
    if (value >= ARM64_REG_X0 && value <= ARM64_REG_X28) return value - ARM64_REG_X0 + 32;
    if (value == ARM64_REG_FP) return 29 + 32;
    if (value == ARM64_REG_LR) return 30 + 32;
    if (value == ARM64_REG_SP) return 31 + 32 + 64;
    if (value == ARM64_REG_WSP) return 31 + 64;
    if (value == ARM64_REG_WZR) return 31 + 128;
    if (value == ARM64_REG_XZR) return 31 + 32 + 128;
    return -1;
}

int shift(arm64_shifter value) {
    switch (value) {
        case ARM64_SFT_INVALID: return 0;
        case ARM64_SFT_LSL: return 1;
        case ARM64_SFT_LSR: return 2;
        case ARM64_SFT_ASR: return 3;
        case ARM64_SFT_ROR: return 4;
        default: return -1;
    }
}

int extend(arm64_extender value) {
    switch (value) {
        case ARM64_EXT_INVALID: return 0;
        case ARM64_EXT_UXTB: return 1;
        case ARM64_EXT_UXTH: return 2;
        case ARM64_EXT_UXTW: return 3;
        case ARM64_EXT_UXTX: return 4;
        case ARM64_EXT_SXTB: return 5;
        case ARM64_EXT_SXTH: return 6;
        case ARM64_EXT_SXTW: return 7;
        case ARM64_EXT_SXTX: return 8;
        default: return -1;
    }
}
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_io_github_nickji2019_kernelsymbolextractor_internal_decoder_CapstoneAarch64Decoder_nativeOpen(
        JNIEnv* env, jclass, jint fault_stage) {
    jlongArray result = env->NewLongArray(2);
    if (!result) return nullptr;
    jlong values[2] = {};
    int major = 0, minor = 0;
    cs_version(&major, &minor);
    if (major != 5 || minor != 0) {
        values[0] = -1;
        env->SetLongArrayRegion(result, 0, 2, values);
        return result;
    }
    auto* state = new (std::nothrow) DecoderState{};
    if (!state) {
        values[0] = -4;
        env->SetLongArrayRegion(result, 0, 2, values);
        return result;
    }
    const cs_err open_result = fault_stage == 1 ? CS_ERR_ARCH :
            cs_open(CS_ARCH_ARM64, CS_MODE_LITTLE_ENDIAN, &state->handle);
    if (open_result != CS_ERR_OK) {
        delete state;
        values[0] = -2;
        env->SetLongArrayRegion(result, 0, 2, values);
        return result;
    }
    if (fault_stage == 2 || cs_option(state->handle, CS_OPT_DETAIL, CS_OPT_ON) != CS_ERR_OK) {
        cs_close(&state->handle);
        delete state;
        values[0] = -3;
        env->SetLongArrayRegion(result, 0, 2, values);
        return result;
    }
    state->instruction = fault_stage == 3 ? nullptr : cs_malloc(state->handle);
    if (!state->instruction) {
        cs_close(&state->handle);
        delete state;
        values[0] = -4;
        env->SetLongArrayRegion(result, 0, 2, values);
        return result;
    }
    values[1] = reinterpret_cast<jlong>(state);
    env->SetLongArrayRegion(result, 0, 2, values);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_nickji2019_kernelsymbolextractor_internal_decoder_CapstoneAarch64Decoder_nativeClose(
        JNIEnv*, jclass, jlong pointer) {
    auto* state = reinterpret_cast<DecoderState*>(pointer);
    if (!state) return -1;
    cs_free(state->instruction, 1);
    auto result = cs_close(&state->handle);
    delete state;
    return result == CS_ERR_OK ? 0 : -1;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_io_github_nickji2019_kernelsymbolextractor_internal_decoder_CapstoneAarch64Decoder_nativeDecode(
        JNIEnv* env, jclass, jlong pointer, jint word, jlong pc, jint fault_stage) {
    auto* state = reinterpret_cast<DecoderState*>(pointer);
    if (!state) return nullptr;
    if (fault_stage == 1 || fault_stage == 2) {
        jclass failure = env->FindClass(fault_stage == 1 ? "java/lang/IllegalStateException" :
                                                              "java/lang/OutOfMemoryError");
        if (failure) env->ThrowNew(failure, "injected decoder JNI failure");
        return nullptr;
    }
    uint8_t bytes[4] = {static_cast<uint8_t>(word), static_cast<uint8_t>(word >> 8),
                        static_cast<uint8_t>(word >> 16), static_cast<uint8_t>(word >> 24)};
    const uint8_t* cursor = bytes;
    size_t remaining = 4;
    uint64_t address = static_cast<uint64_t>(pc);
    jlong wire[3 + 8 * 10] = {};
    if (!cs_disasm_iter(state->handle, &cursor, &remaining, &address, state->instruction)) {
        wire[0] = cs_errno(state->handle) == CS_ERR_OK ? 1 : 2;
    } else if (remaining != 0 || !state->instruction->detail) {
        wire[0] = 2; // Failed
    } else {
        const cs_arm64& detail = state->instruction->detail->arm64;
        int mapped = mnemonic(state->instruction->id, detail.cc);
        const uint32_t bits = static_cast<uint32_t>(word);
        const bool g8a_orr_raw = (bits & 0xffe0fc00U) == 0xaa008000U &&
                ((bits >> 5) & 31U) != 31U;
        const bool g8a_ldrsw_raw = (bits & 0xffc00000U) == 0xb9800000U;
        const bool g9a_and_raw = (bits & 0xfffffc00U) == 0x92407c00U &&
                (bits & 31U) != 31U && ((bits >> 5) & 31U) != 31U;
        const bool g9a_bl_raw = (bits & 0xfc000000U) == 0x94000000U;
        const uint32_t g12b_ldar_class = bits & 0xfffffc00U;
        const bool g12b_ldar_raw = g12b_ldar_class == 0x88dffc00U ||
                g12b_ldar_class == 0xc8dffc00U;
        if ((g8a_orr_raw && mapped != 36) || (g8a_ldrsw_raw && mapped != 38) ||
                (g9a_and_raw && mapped != 39) || (g9a_bl_raw && mapped != 2) ||
                (g12b_ldar_raw && mapped != 41)) {
            wire[0] = 2;
            mapped = 0;
        }
        if (mapped == 2) {
            const bool raw_bl = (bits & 0xfc000000U) == 0x94000000U;
            int64_t immediate = bits & 0x03ffffffU;
            if ((immediate & 0x02000000) != 0) immediate -= 0x04000000;
            const int64_t offset = immediate * 4;
            const uint64_t base = static_cast<uint64_t>(pc);
            const bool overflow = offset >= 0
                    ? base > UINT64_MAX - static_cast<uint64_t>(offset)
                    : base < static_cast<uint64_t>(-offset);
            const bool detail_target = detail.op_count == 1 &&
                    detail.operands[0].type == ARM64_OP_IMM;
            if (!raw_bl || !detail_target || (!overflow &&
                    static_cast<uint64_t>(detail.operands[0].imm) != base + offset)) {
                wire[0] = 2;
                mapped = 0;
            }
        }
        const bool move_wide_family = (bits & 0x1f800000U) == 0x12800000U;
        uint32_t move_imm16 = 0;
        uint32_t move_shift = 0;
        if (move_wide_family) {
            const uint32_t sf = (bits >> 31) & 1U;
            const uint32_t opc = (bits >> 29) & 3U;
            const uint32_t hw = (bits >> 21) & 3U;
            const uint32_t rd = bits & 31U;
            const int expected = opc == 2U ? 24 : opc == 0U ? 25 : opc == 3U ? 26 : 0;
            const int encoded_reg = static_cast<int>(rd | (sf ? 32U : 0U) | (rd == 31U ? 128U : 0U));
            const int decoded_reg = detail.op_count > 0 && detail.operands[0].type == ARM64_OP_REG
                    ? reg(detail.operands[0].reg) : -1;
            const unsigned int id = state->instruction->id;
            const bool id_matches = (expected == 24 && (id == ARM64_INS_MOVZ || id == ARM64_INS_MOV)) ||
                    (expected == 25 && (id == ARM64_INS_MOVN || id == ARM64_INS_MOV)) ||
                    (expected == 26 && id == ARM64_INS_MOVK);
            if (expected == 0 || (sf == 0U && hw >= 2U) || detail.op_count != 2 ||
                    detail.operands[1].type != ARM64_OP_IMM || decoded_reg != encoded_reg || !id_matches) {
                mapped = 0; // Successfully decoded, but semantic detail cannot certify this family.
            } else {
                mapped = expected;
                move_imm16 = (bits >> 5) & 0xffffU;
                move_shift = hw * 16U;
            }
        }
        wire[1] = mapped;
        if (mapped != 0) {
            int count = 0;
            if (move_wide_family) {
                const uint32_t rd = bits & 31U;
                const uint32_t sf = (bits >> 31) & 1U;
                wire[3] = 1;
                wire[4] = static_cast<jlong>(rd | (sf ? 32U : 0U) | (rd == 31U ? 128U : 0U));
                wire[13] = 6;
                wire[14] = static_cast<jlong>(move_imm16);
                wire[15] = static_cast<jlong>(move_shift);
                count = 2;
            } else if (mapped >= 27 && mapped <= 41) {
                const auto encoded_x_value = [](uint32_t number) {
                    return static_cast<jlong>(number | 32U | (number == 31U ? 128U : 0U));
                };
                const auto encoded_w_value = [](uint32_t number) {
                    return static_cast<jlong>(number | (number == 31U ? 128U : 0U));
                };
                const auto encoded_x_base = [](uint32_t number) {
                    return static_cast<jlong>(number | 32U | (number == 31U ? 64U : 0U));
                };
                const auto exact_reg = [&](int index, jlong expected) {
                    return index < detail.op_count && detail.operands[index].type == ARM64_OP_REG &&
                            reg(detail.operands[index].reg) == expected &&
                            detail.operands[index].shift.type == ARM64_SFT_INVALID &&
                            detail.operands[index].shift.value == 0 &&
                            detail.operands[index].ext == ARM64_EXT_INVALID;
                };
                const auto exact_mem = [&](int index, jlong base, int64_t displacement) {
                    return index < detail.op_count && detail.operands[index].type == ARM64_OP_MEM &&
                            reg(detail.operands[index].mem.base) == base &&
                            detail.operands[index].mem.index == ARM64_REG_INVALID &&
                            detail.operands[index].mem.disp == displacement &&
                            detail.operands[index].shift.type == ARM64_SFT_INVALID &&
                            detail.operands[index].shift.value == 0 &&
                            detail.operands[index].ext == ARM64_EXT_INVALID;
                };
                const auto exact_reg_access = [&](int index, jlong expected, uint8_t access) {
                    return exact_reg(index, expected) && detail.operands[index].access == access;
                };
                const auto exact_shifted_reg_access = [&](int index, jlong expected,
                                                          arm64_shifter shifter,
                                                          unsigned int amount, uint8_t access) {
                    return index < detail.op_count && detail.operands[index].type == ARM64_OP_REG &&
                            reg(detail.operands[index].reg) == expected &&
                            detail.operands[index].shift.type == shifter &&
                            detail.operands[index].shift.value == amount &&
                            detail.operands[index].ext == ARM64_EXT_INVALID &&
                            detail.operands[index].access == access;
                };
                const auto exact_mem_access = [&](int index, jlong base, int64_t displacement,
                                                  uint8_t access) {
                    return exact_mem(index, base, displacement) &&
                            detail.operands[index].access == access;
                };
                const auto put_reg = [&](int index, jlong encoded) {
                    jlong* field = &wire[3 + index * 10];
                    field[0] = 1;
                    field[1] = encoded;
                };
                const auto put_shifted_reg = [&](int index, jlong encoded, int shifter,
                                                 unsigned int amount) {
                    jlong* field = &wire[3 + index * 10];
                    field[0] = 1;
                    field[1] = encoded;
                    field[2] = shifter;
                    field[3] = amount;
                };
                const auto put_immediate = [&](int index, jlong value) {
                    jlong* field = &wire[3 + index * 10];
                    field[0] = 2;
                    field[1] = value;
                };
                const auto put_memory = [&](int index, jlong base, int64_t displacement,
                                            int addressing, bool writeback) {
                    jlong* field = &wire[3 + index * 10];
                    field[0] = 4;
                    field[1] = base;
                    field[2] = -1;
                    field[3] = displacement;
                    field[4] = addressing;
                    field[5] = writeback ? 1 : 0;
                };
                bool exact = false;
                if (mapped == 27 || mapped == 28) {
                    exact = bits == (mapped == 27 ? 0xd503233fU : 0xd50323bfU) &&
                            detail.op_count == 0;
                } else if (mapped == 40) {
                    exact = bits == 0xd503245fU && detail.op_count == 0;
                } else if (mapped == 29) {
                    const uint32_t immediate = (bits >> 5) & 0xffffU;
                    exact = (bits & 0xffe0001fU) == 0xd4200000U && detail.op_count == 1 &&
                            detail.operands[0].type == ARM64_OP_IMM &&
                            detail.operands[0].imm == immediate;
                    if (exact) { put_immediate(0, immediate); count = 1; }
                } else if (mapped == 30) {
                    const uint32_t prfop = bits & 31U;
                    const uint32_t base = (bits >> 5) & 31U;
                    const int64_t displacement = static_cast<int64_t>((bits >> 10) & 0xfffU) * 8;
                    exact = (bits & 0xffc00000U) == 0xf9800000U && detail.op_count == 1 &&
                            !detail.writeback && !detail.post_index &&
                            exact_mem(0, encoded_x_base(base), displacement);
                    if (exact) {
                        put_immediate(0, prfop);
                        put_memory(1, encoded_x_base(base), displacement, 0, false);
                        count = 2;
                    }
                } else if (mapped == 31) {
                    const uint32_t destination = bits & 31U;
                    const uint32_t base = (bits >> 5) & 31U;
                    const uint32_t instruction_class = bits & 0xfffffc00U;
                    const bool w_form = instruction_class == 0x885f7c00U;
                    exact = (w_form || instruction_class == 0xc85f7c00U) && detail.op_count == 2 &&
                            !detail.writeback && !detail.post_index &&
                            exact_reg_access(0, w_form ? encoded_w_value(destination) :
                                             encoded_x_value(destination), CS_AC_WRITE) &&
                            exact_mem_access(1, encoded_x_base(base), 0, CS_AC_READ);
                    if (exact) {
                        put_reg(0, w_form ? encoded_w_value(destination) :
                                encoded_x_value(destination));
                        put_memory(1, encoded_x_base(base), 0, 0, false);
                        count = 2;
                    }
                } else if (mapped == 32) {
                    const uint32_t status = (bits >> 16) & 31U;
                    const uint32_t value = bits & 31U;
                    const uint32_t base = (bits >> 5) & 31U;
                    const uint32_t instruction_class = bits & 0xffe0fc00U;
                    const bool w_form = instruction_class == 0x88007c00U;
                    exact = (w_form || instruction_class == 0xc8007c00U) && detail.op_count == 3 &&
                            !detail.writeback && !detail.post_index &&
                            exact_reg_access(0, encoded_w_value(status), CS_AC_WRITE) &&
                            exact_reg_access(1, w_form ? encoded_w_value(value) :
                                             encoded_x_value(value), CS_AC_READ) &&
                            exact_mem_access(2, encoded_x_base(base), 0, CS_AC_READ);
                    if (exact) {
                        put_reg(0, encoded_w_value(status));
                        put_reg(1, w_form ? encoded_w_value(value) : encoded_x_value(value));
                        put_memory(2, encoded_x_base(base), 0, 0, false);
                        count = 3;
                    }
                } else if (mapped == 33) {
                    const uint32_t option = (bits >> 8) & 15U;
                    exact = (bits & 0xfffff0ffU) == 0xd50330bfU && detail.op_count == 1 &&
                            detail.operands[0].type == ARM64_OP_BARRIER &&
                            static_cast<uint32_t>(detail.operands[0].barrier) == option;
                    if (exact) { put_immediate(0, option); count = 1; }
                } else if (mapped == 34) {
                    const bool offset = (bits & 0xffc00000U) == 0xa9400000U;
                    const bool post_index = (bits & 0xffc00000U) == 0xa8c00000U;
                    const uint32_t first = bits & 31U;
                    const uint32_t base = (bits >> 5) & 31U;
                    const uint32_t second = (bits >> 10) & 31U;
                    int64_t imm7 = (bits >> 15) & 0x7fU;
                    if ((imm7 & 0x40) != 0) imm7 -= 0x80;
                    const int64_t displacement = imm7 * 8;
                    const bool common = (offset || post_index) &&
                            exact_reg(0, encoded_x_value(first)) &&
                            exact_reg(1, encoded_x_value(second));
                    if (offset) {
                        exact = common && detail.op_count == 3 && !detail.writeback &&
                                !detail.post_index && exact_mem(2, encoded_x_base(base), displacement);
                    } else if (post_index) {
                        exact = common && detail.op_count == 4 && detail.writeback &&
                                detail.post_index && exact_mem(2, encoded_x_base(base), 0) &&
                                detail.operands[3].type == ARM64_OP_IMM &&
                                detail.operands[3].imm == displacement;
                    }
                    if (exact) {
                        put_reg(0, encoded_x_value(first));
                        put_reg(1, encoded_x_value(second));
                        put_memory(2, encoded_x_base(base), displacement,
                                post_index ? 2 : 0, post_index);
                        count = 3;
                    }
                } else if (mapped == 35 || mapped == 36) {
                    const uint32_t destination = bits & 31U;
                    const uint32_t left = (bits >> 5) & 31U;
                    const uint32_t right = (bits >> 16) & 31U;
                    const bool bics = mapped == 35;
                    const bool shifted_x_orr = mapped == 36 &&
                            (bits & 0xffe0fc00U) == 0xaa008000U;
                    const uint32_t expected_class = bics ? 0xea200000U :
                            shifted_x_orr ? 0xaa008000U : 0x2a000000U;
                    const auto encoded_value = [&](uint32_t number) {
                        return bics || shifted_x_orr ? encoded_x_value(number) :
                                encoded_w_value(number);
                    };
                    exact = (bits & 0xffe0fc00U) == expected_class &&
                            (!bics ? left != 31U : true) && detail.op_count == 3 &&
                            !detail.writeback && !detail.post_index &&
                            exact_reg_access(0, encoded_value(destination), CS_AC_WRITE) &&
                            exact_reg_access(1, encoded_value(left), CS_AC_READ) &&
                            (shifted_x_orr ? exact_shifted_reg_access(2,
                                    encoded_value(right), ARM64_SFT_LSL, 32, CS_AC_READ) :
                                    exact_reg_access(2, encoded_value(right), CS_AC_READ));
                    if (exact) {
                        put_reg(0, encoded_value(destination));
                        put_reg(1, encoded_value(left));
                        if (shifted_x_orr) {
                            put_shifted_reg(2, encoded_value(right), 1, 32);
                        } else {
                            put_reg(2, encoded_value(right));
                        }
                        count = 3;
                    }
                } else if (mapped == 37) {
                    const uint32_t status = (bits >> 16) & 31U;
                    const uint32_t value = bits & 31U;
                    const uint32_t base = (bits >> 5) & 31U;
                    exact = (bits & 0xffe0fc00U) == 0xc800fc00U && detail.op_count == 3 &&
                            !detail.writeback && !detail.post_index &&
                            exact_reg_access(0, encoded_w_value(status), CS_AC_WRITE) &&
                            exact_reg_access(1, encoded_x_value(value), CS_AC_READ) &&
                            exact_mem_access(2, encoded_x_base(base), 0, CS_AC_READ);
                    if (exact) {
                        put_reg(0, encoded_w_value(status));
                        put_reg(1, encoded_x_value(value));
                        put_memory(2, encoded_x_base(base), 0, 0, false);
                        count = 3;
                    }
                } else if (mapped == 38) {
                    const uint32_t destination = bits & 31U;
                    const uint32_t base = (bits >> 5) & 31U;
                    const int64_t displacement =
                            static_cast<int64_t>((bits >> 10) & 0xfffU) * 4;
                    exact = (bits & 0xffc00000U) == 0xb9800000U && detail.op_count == 2 &&
                            !detail.writeback && !detail.post_index &&
                            exact_reg_access(0, encoded_x_value(destination), CS_AC_WRITE) &&
                            exact_mem_access(1, encoded_x_base(base), displacement, CS_AC_READ);
                    if (exact) {
                        put_reg(0, encoded_x_value(destination));
                        put_memory(1, encoded_x_base(base), displacement, 0, false);
                        count = 2;
                    }
                } else if (mapped == 41) {
                    const uint32_t destination = bits & 31U;
                    const uint32_t base = (bits >> 5) & 31U;
                    const uint32_t instruction_class = bits & 0xfffffc00U;
                    const bool w_form = instruction_class == 0x88dffc00U;
                    exact = (w_form || instruction_class == 0xc8dffc00U) &&
                            detail.op_count == 2 && !detail.writeback && !detail.post_index &&
                            exact_reg_access(0, w_form ? encoded_w_value(destination) :
                                    encoded_x_value(destination), CS_AC_WRITE) &&
                            exact_mem_access(1, encoded_x_base(base), 0, CS_AC_READ);
                    if (exact) {
                        put_reg(0, w_form ? encoded_w_value(destination) :
                                encoded_x_value(destination));
                        put_memory(1, encoded_x_base(base), 0, 0, false);
                        count = 2;
                    }
                } else {
                    const uint32_t destination = bits & 31U;
                    const uint32_t source = (bits >> 5) & 31U;
                    const bool supported_raw = (bits & 0xfffffc00U) == 0x92407c00U &&
                            destination != 31U && source != 31U;
                    exact = supported_raw && detail.op_count == 3 &&
                            !detail.writeback && !detail.post_index &&
                            exact_reg_access(0, encoded_x_value(destination), CS_AC_WRITE) &&
                            exact_reg_access(1, encoded_x_value(source), CS_AC_READ) &&
                            detail.operands[2].type == ARM64_OP_IMM &&
                            static_cast<uint64_t>(detail.operands[2].imm) == 0xffffffffULL;
                    if (exact) {
                        put_reg(0, encoded_x_value(destination));
                        put_reg(1, encoded_x_value(source));
                        put_immediate(2, 0xffffffffULL);
                        count = 3;
                    }
                }
                if (!exact) {
                    if ((mapped == 36 && g8a_orr_raw) || (mapped == 38 && g8a_ldrsw_raw) ||
                            (mapped == 39 && g9a_and_raw) || mapped == 41)
                        wire[0] = 2;
                    mapped = 0;
                    wire[1] = 0;
                    count = 0;
                }
            } else {
            for (int i = 0; i < detail.op_count; ++i) {
                const cs_arm64_op& op = detail.operands[i];
                jlong* field = &wire[3 + count * 10];
                if (op.type == ARM64_OP_REG) {
                    field[0] = 1;
                    field[1] = reg(op.reg);
                    field[2] = op.ext == ARM64_EXT_INVALID ? shift(op.shift.type) : 0;
                    field[3] = op.shift.value;
                    field[4] = extend(op.ext);
                    if (field[1] < 0 || field[2] < 0 || field[4] < 0) { wire[0] = 2; break; }
                } else if (op.type == ARM64_OP_IMM) {
                    const bool branch_target = direct_target_mnemonic(mapped) &&
                            i == detail.op_count - 1;
                    field[0] = branch_target || (mapped == 7 && i == 1) ? 3 : 2;
                    field[1] = op.imm;
                } else if (op.type == ARM64_OP_MEM) {
                    field[0] = 4;
                    field[1] = reg(op.mem.base);
                    field[2] = op.mem.index == ARM64_REG_INVALID ? -1 : reg(op.mem.index);
                    field[3] = op.mem.disp;
                    field[4] = detail.writeback ? (detail.post_index ? 2 : 1) : 0;
                    field[5] = detail.writeback ? 1 : 0;
                    field[6] = op.ext == ARM64_EXT_INVALID ? shift(op.shift.type) : 0;
                    field[7] = op.shift.value;
                    field[8] = extend(op.ext);
                    if (field[1] < 0 || (op.mem.index != ARM64_REG_INVALID && field[2] < 0) ||
                            field[6] < 0 || field[8] < 0) { wire[0] = 2; break; }
                    if (detail.post_index && i + 1 < detail.op_count &&
                            detail.operands[i + 1].type == ARM64_OP_IMM) {
                        field[3] = detail.operands[++i].imm;
                    }
                } else if (op.type == ARM64_OP_REG_MRS ||
                           (mapped == 1 && op.type == ARM64_OP_SYS)) {
                    field[0] = 5;
                    field[1] = static_cast<int>(op.reg) == ARM64_SYSREG_SP_EL0 ? 1 : 0;
                } else {
                    wire[0] = 2;
                    break;
                }
                ++count;
            }
            // Capstone omits RET's architectural default LR operand for `ret`.
            // Keep the typed decoder projection explicit and stable as X30.
            if (wire[0] == 0 && mapped == 20 && count == 0) {
                wire[3] = 1;
                wire[4] = reg(ARM64_REG_LR);
                count = 1;
            }
            }
            wire[2] = count;
        }
    }
    jlongArray result = env->NewLongArray(3 + 8 * 10);
    if (result) env->SetLongArrayRegion(result, 0, 3 + 8 * 10, wire);
    return result;
}
