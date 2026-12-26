#include "sleigh.hh"
#include "loadimage.hh"
#include "slaformat.hh"
#include <jni.h>
#include <array>
#include <atomic>
#include <cstring>
#include <limits>
#include <map>
#include <memory>
#include <mutex>
#include <sstream>
#include <vector>

using namespace ghidra;
namespace {
std::once_flag ids;
std::atomic<int> live{0};
struct Unknown {};
struct Budget {};
struct Contract {};
class Input final : public LoadImage {
public:
    uintb pc = 0;
    std::array<uint1,16> bytes{};
    Input():LoadImage("semantic") {}
    void loadFill(uint1 *out,int4 size,const Address &address) override {
        uintb at=address.getOffset();
        if(size<0 || at<pc || at-pc>16 || static_cast<uintb>(size)>16-(at-pc)) throw Contract{};
        std::memcpy(out,bytes.data()+(at-pc),static_cast<size_t>(size));
    }
    string getArchType() const override {return "AARCH64";}
    void adjustVma(long) override {throw Contract{};}
};
class MemorySleigh final : public Sleigh {
public:
    using Sleigh::Sleigh;
    void initializeBytes(const std::string &bytes) {
        sla::FormatDecode decoder(this);
        std::istringstream stream(bytes, std::ios::binary);
        decoder.ingestStream(stream);
        decode(decoder);
        DocumentStorage document;
        Sleigh::initialize(document);
    }
};
struct Owner {
    Input input;
    ContextInternal context;
    MemorySleigh translator;
    std::array<VarnodeData,43> registers;
    std::map<uintb,std::array<uint1,16>> seen;
    explicit Owner(const std::string &bytes):translator(&input,&context) {
        translator.initializeBytes(bytes);
        for(int i=0;i<31;i++) registers[i]=translator.getRegister("x"+std::to_string(i));
        registers[31]=translator.getRegister("sp");
        const char *flags[]={"NG","ZR","CY","OV","pc"};
        for(int i=0;i<5;i++) registers[32+i]=translator.getRegister(flags[i]);
        registers[37]=translator.getRegister("sp_el0");
        const char *scratch[]={"tmpCY","tmpOV","tmpNG","tmpZR","shift_carry"};
        for(int i=0;i<5;i++) registers[38+i]=translator.getRegister(scratch[i]);
        ++live;
    }
    ~Owner(){--live;}
};
using Node=std::array<jlong,4>;
class Emit final : public PcodeEmit {
    Owner &owner;
    int maximum;
    std::map<uintb,jlong> temps;
    Node node(const VarnodeData &v) {
        if(v.size!=1 && v.size!=2 && v.size!=4 && v.size!=8) throw Unknown{};
        if(v.space->getType()==IPTR_CONSTANT) return {1,static_cast<jlong>(v.offset),0,v.size};
        if(v.space==owner.translator.getUniqueSpace()) {
            auto item=temps.find(v.offset);
            if(item==temps.end()) {
                if(temps.size()>=1024) throw Budget{};
                item=temps.emplace(v.offset,static_cast<jlong>(temps.size())).first;
            }
            return {3,item->second,0,v.size};
        }
        for(size_t i=0;i<owner.registers.size();i++) {
            const auto &reg=owner.registers[i];
            if(v.space==reg.space && v.offset>=reg.offset && v.offset-reg.offset<=static_cast<uintb>(reg.size)
                && static_cast<uintb>(v.size)<=reg.size-(v.offset-reg.offset))
                return {2,static_cast<jlong>(i),static_cast<jlong>(v.offset-reg.offset),v.size};
        }
        throw Unknown{};
    }
public:
    std::vector<jlong> wire{3,0,4,0};
    Emit(Owner &context,int max):owner(context),maximum(max) {}
    void dump(const Address &,OpCode opcode,VarnodeData *out,VarnodeData *in,int4 count) override {
        if(wire[3]>=maximum) throw Budget{};
        int tag=0;
        switch(opcode) {
            case CPUI_COPY:tag=1;break;
            case CPUI_LOAD:tag=2;break;
            case CPUI_INT_ADD:tag=3;break;
            case CPUI_INT_SUB:tag=4;break;
            case CPUI_INT_ZEXT:tag=5;break;
            case CPUI_SUBPIECE:tag=6;break;
            case CPUI_INT_EQUAL:tag=7;break;
            case CPUI_INT_NOTEQUAL:tag=8;break;
            case CPUI_BRANCH:tag=9;break;
            case CPUI_CBRANCH:tag=10;break;
            case CPUI_RETURN:tag=11;break;
            case CPUI_INT_SEXT:tag=12;break;
            case CPUI_INT_LEFT:tag=13;break;
            case CPUI_INT_OR:tag=14;break;
            case CPUI_CALL:tag=15;break;
            case CPUI_STORE:tag=16;break;
            case CPUI_INT_CARRY:case CPUI_INT_SCARRY:case CPUI_INT_SLESS:tag=17;break;
            default:throw Unknown{};
        }
        if(count<1 || count>3) throw Contract{};
        Node output=out?node(*out):Node{0,0,0,0};
        std::vector<Node> inputs;
        int begin=0;
        if(opcode==CPUI_LOAD || opcode==CPUI_STORE) {
            if(count!=(opcode==CPUI_LOAD?2:3) || in[0].space->getType()!=IPTR_CONSTANT
                    || in[0].getSpaceFromConst()!=owner.translator.getDefaultDataSpace()) throw Unknown{};
            begin=1;
        }
        for(int i=begin;i<count;i++) {
            if((opcode==CPUI_BRANCH || opcode==CPUI_CBRANCH || opcode==CPUI_CALL) && i==0) {
                // Constant-space branch targets are p-code-relative, never machine addresses.
                if(in[i].space!=owner.translator.getDefaultCodeSpace() || in[i].size!=8 || (in[i].offset&3)) throw Unknown{};
                inputs.push_back({4,static_cast<jlong>(in[i].offset),0,8});
            } else inputs.push_back(node(in[i]));
        }
        if(wire.size()+6+4*inputs.size()>4612) throw Budget{};
        wire.push_back(tag); wire.insert(wire.end(),output.begin(),output.end());
        wire.push_back(inputs.size());
        for(const auto &input:inputs) wire.insert(wire.end(),input.begin(),input.end());
        ++wire[3];
    }
};
jlongArray array(JNIEnv *env,const jlong *values,jsize size) {
    if(env->ExceptionCheck()) return nullptr;
    auto result=env->NewLongArray(size);
    if(result) env->SetLongArrayRegion(result,0,size,values);
    return result;
}
std::string language(JNIEnv *env,jbyteArray value) {
    if(!value) throw Contract{};
    jsize size=env->GetArrayLength(value);
    if(size<=0 || size>2*1024*1024) throw Contract{};
    std::string bytes(static_cast<size_t>(size), '\0');
    env->GetByteArrayRegion(value,0,size,reinterpret_cast<jbyte*>(bytes.data()));
    if(env->ExceptionCheck()) throw Contract{};
    return bytes;
}
}
#define JNI(name) Java_io_github_nickji2019_kernelsymbolextractor_internal_sleigh_NativeBindings_##name
extern "C" JNIEXPORT jlongArray JNICALL JNI(openNative)(JNIEnv *env,jclass,jbyteArray bytes) {
    try {
        std::call_once(ids,[]{AttributeId::initialize();ElementId::initialize();});
        auto owned=std::make_unique<Owner>(language(env,bytes));
        const std::array<jlong,3> wire{3,0,static_cast<jlong>(reinterpret_cast<uintptr_t>(owned.get()))};
        auto result=array(env,wire.data(),wire.size());
        if(result && !env->ExceptionCheck()) owned.release();
        return result;
    } catch(const std::bad_alloc &) {
        const std::array<jlong,3> failed{3,5,0};
        return array(env,failed.data(),failed.size());
    } catch(const LowlevelError &) {} catch(const std::exception &) {} catch(...) {}
    const std::array<jlong,3> failed{3,3,0};
    return array(env,failed.data(),failed.size());
}
extern "C" JNIEXPORT jlongArray JNICALL JNI(liftNative)(JNIEnv *env,jclass,jlong pointer,jintArray input,jlong pc,jint maxOps) {
    std::array<jlong,4> failure{3,4,0,0};
    try {
        if(!pointer || !input || env->GetArrayLength(input)!=4 || pc<0 || (pc&3)
                || pc>std::numeric_limits<jlong>::max()-16 || maxOps<0 || maxOps>256) throw Contract{};
        auto &owner=*reinterpret_cast<Owner*>(static_cast<uintptr_t>(pointer));
        std::array<jint,4> words;
        env->GetIntArrayRegion(input,0,4,words.data());
        if(env->ExceptionCheck()) return nullptr;
        std::array<uint1,16> bytes;
        for(unsigned i=0;i<16;i++) bytes[i]=static_cast<uint1>(static_cast<uint32_t>(words[i/4])>>((i%4)*8));
        auto found=owner.seen.find(static_cast<uintb>(pc));
        if(found!=owner.seen.end() && found->second!=bytes) throw Contract{};
        if(found==owner.seen.end()) {
            if(owner.seen.size()>=1024) throw Budget{};
            owner.seen.emplace(static_cast<uintb>(pc),bytes);
        }
        owner.input.pc=static_cast<uintb>(pc); owner.input.bytes=bytes;
        Emit emit(owner,maxOps);
        if(owner.translator.oneInstruction(emit,Address(owner.translator.getDefaultCodeSpace(),static_cast<uintb>(pc)))!=4) throw Contract{};
        return array(env,emit.wire.data(),emit.wire.size());
    } catch(const Unknown &) {failure[1]=1;}
      catch(const Budget &) {failure[1]=2;}
      catch(const Contract &) {failure[1]=4;}
      catch(const std::bad_alloc &) {failure[1]=5;}
      catch(const LowlevelError &) {failure[1]=3;}
      catch(const std::exception &) {failure[1]=3;}
      catch(...) {failure[1]=3;}
    return array(env,failure.data(),failure.size());
}
extern "C" JNIEXPORT void JNICALL JNI(closeNative)(JNIEnv *,jclass,jlong pointer) {
    delete reinterpret_cast<Owner*>(static_cast<uintptr_t>(pointer));
}
extern "C" JNIEXPORT jint JNICALL JNI(liveNative)(JNIEnv *,jclass) {return live.load();}
extern "C" JNIEXPORT jint JNICALL JNI(revisionNative)(JNIEnv *,jclass) {return 3;}
extern "C" JNIEXPORT jstring JNICALL JNI(identityNative)(JNIEnv *env,jclass) {
    return env->NewStringUTF(KSE_BACKEND_IDENTITY);
}
