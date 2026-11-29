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
int mnemonic(unsigned int id) {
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
        default: return 0;
    }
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
Java_io_github_nickji2019_kernelsymbolextractor_android_internal_CapstoneAarch64Decoder_nativeOpen(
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
Java_io_github_nickji2019_kernelsymbolextractor_android_internal_CapstoneAarch64Decoder_nativeClose(
        JNIEnv*, jclass, jlong pointer) {
    auto* state = reinterpret_cast<DecoderState*>(pointer);
    if (!state) return -1;
    cs_free(state->instruction, 1);
    auto result = cs_close(&state->handle);
    delete state;
    return result == CS_ERR_OK ? 0 : -1;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_io_github_nickji2019_kernelsymbolextractor_android_internal_CapstoneAarch64Decoder_nativeDecode(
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
        const int mapped = mnemonic(state->instruction->id);
        wire[1] = mapped;
        if (mapped != 0) {
            const cs_arm64& detail = state->instruction->detail->arm64;
            int count = 0;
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
                    field[0] = mapped == 2 || (mapped == 7 && i == 1) ? 3 : 2;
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
            wire[2] = count;
        }
    }
    jlongArray result = env->NewLongArray(3 + 8 * 10);
    if (result) env->SetLongArrayRegion(result, 0, 3 + 8 * 10, wire);
    return result;
}
