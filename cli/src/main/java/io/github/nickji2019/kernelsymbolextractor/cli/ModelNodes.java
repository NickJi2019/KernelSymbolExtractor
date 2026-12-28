/*
 * Describes the model types and converts their values to and from the CLI JSON representation.
 */

package io.github.nickji2019.kernelsymbolextractor.cli;

import static java.util.stream.Collectors.collectingAndThen;
import static java.util.stream.Collectors.toList;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CodeRuleObservation;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;

import java.lang.reflect.*;
import java.util.*;

/** Fixed document vocabulary. Only listed public accessors/constructors may cross this boundary. */
final class ModelNodes {
    /** Describes the tagged JSON representation of a model record type. */
    record Shape(Class<?> type, String tag, Field[] fields) {}

    /** Explicit vocabulary fields use accessors available on both Java and Android API 31. */
    record Field(Method accessor) {
        /** Returns the stable JSON field name for this record component. */
        String getName() {
            return accessor.getName();
        }

        /** Returns the accessor used to read this record component. */
        Method getAccessor() {
            return accessor;
        }

        /** Returns the runtime class of this record component. */
        Class<?> getType() {
            return accessor.getReturnType();
        }

        /** Returns the generic type of this record component. */
        Type getGenericType() {
            return accessor.getGenericReturnType();
        }

        /** Returns the record class that declares this component. */
        Class<?> getDeclaringType() {
            return accessor.getDeclaringClass();
        }
    }

    static final Map<Class<?>, Shape> TYPES = new LinkedHashMap<>();
    static final Map<String, Shape> TAGS = new LinkedHashMap<>();

    static {
        record(
                FactOutput.class,
                "fact_output",
                "rawResult,state,outputUsable,selectedCandidate,selection");
        record(
                OutputSelection.class,
                "output_selection",
                "autoSelect,policyId,thresholds,reason,groups,scores,routes,excludedEvidence,blockers,valueRoutes,attemptedRoutes");
        record(
                OutputSelection.Thresholds.class,
                "selection.thresholds",
                "conflictSupport,agreementNumerator,agreementDenominator,minimumLead,gapSupport");
        record(OutputSelection.Agreement.class, "selection.agreement", "numerator,denominator");
        record(OutputSelection.Group.class, "selection.group", "family,values,evidence");
        record(
                OutputSelection.FamilyAgreement.class,
                "selection.family_agreement",
                "family,supportGroups,valueGroups");
        record(
                OutputSelection.Score.class,
                "selection.score",
                "candidate,supportGroups,opposingGroups,mixedGroups,agreement,policySatisfied,families");
        record(OutputSelection.Route.class, "selection.route", "attempt,kind,reason");
        record(
                OutputSelection.ExcludedEvidence.class,
                "selection.excluded_evidence",
                "evidence,reason");
        record(
                CodeAddressMapping.LinuxImage.class,
                "code_mapping.linux_image",
                "resourceOrigin,resourceByteCount");
        record(CodeEventPattern.SystemRegisterRead.class, "event.system_register_read", "register");
        record
        (CodeExpression.RootValue.class, "expression.root_value", "root");
        record
        (CodeExpression.OffsetValue.class, "expression.offset_value", "offset");
        record
        (CodeExpression.Add.class, "expression.add", "left,right");
        record
        (CodeExpression.Read.class, "expression.read", "width,address");
        record
        (CodeExpression.Select.class, "expression.select", "condition,whenTrue,whenFalse");
        record
        (CodeCondition.class, "code_condition", "operator,left,right");
        record
        (RulePattern.CallInput.class, "pattern.call_input", "index,expression");
        record
        (RulePattern.CallArguments.class, "pattern.call_arguments", "scope,callee,inputs");
        record
        (RulePattern.Guarded.class, "pattern.guarded", "root,guard,child");
        record
        (RulePattern.AtomicAccess.class, "pattern.atomic_access", "scope,kind,address,operands");
        record
        (RulePattern.Store.class, "pattern.store", "scope,address,value");
        record
        (RulePattern.CompareAt.class, "pattern.compare_at", "scope,condition");
        record(CodeCapture.class, "code_capture", "name,width");
        record(CodeExpression.CapturedValue.class, "expression.captured_value", "capture");
        record(CodeMemoryAccess.class, "code_memory_access", "address,byteSize");
        record(RulePattern.WithAccessSeparation.class, "pattern.with_access_separation", "accesses,child");
        record(CodeMemorySpan.class, "code_memory_span", "root,byteOffset,byteSize");
        record(RulePattern.WithMemorySeparation.class, "pattern.with_memory_separation", "spans,child");
        record(CodePrivateRegion.class, "code_private_region", "entryRegister,byteOffset,byteSize");
        record(RulePattern.WithPrivateMemory.class, "pattern.with_private_memory", "regions,child");
        record(RulePattern.OnFirstAtomic.class, "pattern.on_first_atomic", "event,child");
        record(RulePattern.CaptureValue.class, "pattern.capture_value", "scope,capture,kind,expected,condition,child");
        record(RulePattern.CaptureAtomicResult.class, "pattern.capture_atomic_result", "capture,access,condition,child");
        record(CodeExpression.Load.class, "expression.load", "width,offset");
        record(CodeExpression.Constant.class, "expression.constant", "width,bits");
        record(CodeExpression.Subtract.class, "expression.subtract", "left,right");
        record
        (CodeExpression.BitAnd.class, "expression.bit_and", "left,right");
        record(CodeExpression.BitOr.class, "expression.bit_or", "left,right");
        record(CodeExpression.ZeroExtend.class, "expression.zero_extend", "input,width");
        record(CodeExpression.SignExtend.class, "expression.sign_extend", "input,width");
        record(CodeExpression.ShiftLeft.class, "expression.shift_left", "input,amount");
        record(CodePredicateRule.class, "code_predicate_rule", "target,pattern,label");
        record(CodeRoot.Argument.class, "root.argument", "index");
        record(CodeRoot.GlobalAddress.class, "root.global_address", "symbol");
        record(CodeRoot.PointerLoad.class, "root.pointer_load", "parent,byteDisplacement");
        record(
                CodeRuleObservation.class,
                "code_rule_observation",
                "rule,terminal,complete,instructions,dependencies,mapping,semanticProof");
        record(CodeRuleSet.class, "code_rule_set", "rules");
        record(CodeScope.class, "code_scope", "function,callees");
        record(
                CodeSemanticProof.class,
                "code_semantic_proof",
                "status,reason,byteOffset,returnSites,coverageClosed,witnesses,obligations");
        record(
                CodeSemanticProof.Witness.class,
                "proof.witness",
                "offsetBindings,physicalSites,offsetBindingSites,predicateValue");
        record(
                CodeSemanticProof.Obligation.class,
                "proof.obligation",
                "scope,kind,status,domainClosed,reason");
        record(CodeWitnessSelection.class, "code_witness_selection", "witnessIndexes");
        record(
                CodeWordRecord.class,
                "code_word_record",
                "textRelativePc,imageOffset,encodedWordLe");
        record(MemberOffsetRule.class, "member_offset_rule", "target,pattern,label,output");
        record(MemberTarget.class, "member_target", "typeName,memberPath");
        record(OffsetVariable.class, "offset_variable", "name");
        record(PredicateTarget.class, "predicate_target", "key");
        record(RulePattern.ReturnCase.class, "pattern.return_case", "guard,expression");
        record(RulePattern.Returns.class, "pattern.returns", "scope,root,cases");
        record(
                RulePattern.CallArgument.class,
                "pattern.call_argument",
                "scope,root,callee,argument,expression");
        record(RulePattern.ValueAt.class, "pattern.value_at", "scope,root,kind,expression");
        record(RulePattern.Exists.class, "pattern.exists", "scope,event");
        record(RulePattern.All.class, "pattern.all", "children");
        record(RulePattern.Any.class, "pattern.any", "children");
        record(RulePattern.DifferentOffsets.class, "pattern.different_offsets", "left,right");
        record(AnalysisRequest.class, "analysis_request", "queries");
        record(
                CandidateEvidence.class,
                "candidate_evidence",
                "factKind,method,source,location,supports,codeRule,codeSelection");
        record(DamageObservation.class, "damage_observation", "reason,checkedRanges,unknownRanges");
        record(DamageRange.class, "damage_range", "logicalRange,sourceLocation");
        record(DependencyLink.class, "dependency_link", "query,candidate");
        record(
                EvidenceLocation.ViewAndLeaf.class,
                "location.view_and_leaf",
                "viewLocation,leafLocation,provenance,source");
        record(
                EvidenceLocation.InitializedObject.class,
                "location.initialized_object",
                "symbolName,typeName,symbolTextOffset,textImageOffset,imageByteOffset,effectiveImageByteCount,objectByteSize");
        record(
                EvidenceLocation.ArtifactByteRange.class,
                "location.artifact_byte_range",
                "offset,length");
        record(
                EvidenceLocation.FunctionOffset.class,
                "location.function_offset",
                "symbolName,functionStart,addressSpace,instructionOffset,byteLength");
        record(EvidenceLocation.LiveRecord.class, "location.live_record", "recordIndex");
        record(EvidenceLocation.Derived.class, "location.derived", "key");
        record(
                EvidenceMethod.class,
                "evidence_method",
                "providerKind,family,recipeCode,supportedFactKinds");
        record(
                ExtractionDiagnostic.class,
                "extraction_diagnostic",
                "severity,code,factKey,providerKind,detailCode");
        record(
                FactAttempt.FromSource.class,
                "attempt.from_source",
                "query,source,state,reason,viewProvenance,codeRule");
        record(
                FactAttempt.FromProvider.class,
                "attempt.from_provider",
                "query,provider,state,reason,codeRule");
        record(FactAttempt.NoInput.class, "attempt.no_input", "query,reason");
        record(FactEntry.class, "fact_entry", "query,result");
        record(
                FactQuery.CodePredicate.class,
                "query.code_predicate",
                "scope,key,verification,providers");
        record(
                FactQuery.MemberOffset.class,
                "query.member_offset",
                "scope,typeName,memberPath,verification,providers");
        record(
                FactQuery.TypeSize.class,
                "query.type_size",
                "scope,typeName,verification,providers");
        record(
                FactQuery.StructLayout.class,
                "query.struct_layout",
                "scope,typeName,verification,providers");
        record(
                FactQuery.EnumValue.class,
                "query.enum_value",
                "scope,typeName,memberName,verification,providers");
        record(
                FactQuery.SymbolLookup.class,
                "query.symbol_lookup",
                "scope,symbolName,addressSpace,sectionName,filter,verification,providers");
        record(
                FactQuery.SymbolNeighbor.class,
                "query.symbol_neighbor",
                "scope,target,addressSpace,direction,filter,verification,providers");
        record(
                FactQuery.InitializedObject.class,
                "query.initialized_object",
                "scope,symbolName,typeName,verification,providers");
        record(
                FactQuery.DeviceTreeNode.class,
                "query.device_tree_node",
                "scope,view,path,providers");
        record(
                FactQuery.DeviceTreeProperty.class,
                "query.device_tree_property",
                "scope,view,path,propertyName,providers");
        record(
                FactQuery.DeviceTreeCompatible.class,
                "query.device_tree_compatible",
                "scope,view,path,providers");
        record(
                FactQuery.DeviceTreeMemory.class,
                "query.device_tree_memory",
                "scope,view,providers");
        record(
                FactQuery.DeviceTreeReservedMemory.class,
                "query.device_tree_reserved_memory",
                "scope,view,providers");
        record(
                FactQuery.PhysicalRegion.class,
                "query.physical_region",
                "scope,view,label,providers");
        record(
                FactQuery.KernelPhysicalLoad.class,
                "query.kernel_physical_load",
                "scope,view,providers");
        record(
                FactQuery.KernelPhysicalOffset.class,
                "query.kernel_physical_offset",
                "scope,view,providers");
        record(
                FactResult.class,
                "fact_result",
                "state,complete,candidates,attempts,diagnostics,supportingFacts,recoveredCandidates");
        record(FactScope.KernelModule.class, "scope.kernel_module", "moduleName");
        record(FactValue.PhysicalRegionValue.class, "value.physical_region_value", "label,range");
        record(FactValue.PhysicalAddressValue.class, "value.physical_address_value", "value");
        record(FactValue.DeviceTreeNodeValue.class, "value.device_tree_node_value", "path");
        record(
                FactValue.DeviceTreePropertyValue.class,
                "value.device_tree_property_value",
                "path,propertyName,bytes");
        record(
                FactValue.DeviceTreeCompatibleValue.class,
                "value.device_tree_compatible_value",
                "path,values");
        record(FactValue.DeviceTreeRange.class, "value.device_tree_range", "nodePath,base,size");
        record(FactValue.DeviceTreeMemoryValue.class, "value.device_tree_memory_value", "ranges");
        record(
                FactValue.DeviceTreeReservedMemoryValue.class,
                "value.device_tree_reserved_memory_value",
                "ranges");
        record(
                FactValue.SymbolNeighborValue.class,
                "value.symbol_neighbor_value",
                "address,addressSpace,aliases");
        record(
                FactValue.SymbolNeighborValue.Alias.class,
                "value.alias",
                "name,category,rawType,size");
        record(FactValue.StructLayoutValue.class, "value.struct_layout_value", "layout");
        record(
                FactValue.InitializedObjectValue.class,
                "value.initialized_object_value",
                "symbolName,typeName,textRelativeOffset,value");
        record(FactValue.UnsignedValue.class, "value.unsigned_value", "value");
        record(FactValue.SignedValue.class, "value.signed_value", "value");
        record(FactValue.FlagValue.class, "value.flag_value", "value");
        record(FactValue.TextValue.class, "value.text_value", "value");
        record(FactValue.OffsetValue.class, "value.offset_value", "value,offsetBase");
        record(
                InitializedValue.IntegerValue.class,
                "initialized.integer_value",
                "bits,widthBits,signed");
        record(InitializedValue.PointerValue.class, "initialized.pointer_value", "bits,space");
        record(
                InitializedValue.ArrayValue.class,
                "initialized.array_value",
                "elementType,elements");
        record(
                InitializedValue.StructValue.class,
                "initialized.struct_value",
                "typeName,byteSize,members");
        record(LayoutMember.class, "layout_member", "name,byteOffset,bitWidth,type");
        record(LayoutType.IntegerType.class, "layout.integer_type", "widthBits,signed");
        record(LayoutType.PointerType.class, "layout.pointer_type", "");
        record(LayoutType.ArrayType.class, "layout.array_type", "elementType,count");
        record(LayoutType.StructType.class, "layout.struct_type", "name,byteSize,members");
        record(LayoutType.UnsupportedType.class, "layout.unsupported_type", "reason");
        record(MemberResult.class, "member_result", "layout,read");
        record(MemberResult.Value.class, "member.value", "value");
        record(MemberResult.Unsupported.class, "member.unsupported", "reason");
        record(MemberResult.Unavailable.class, "member.unavailable", "reason");
        record(MemberResult.Invalid.class, "member.invalid", "reason");
        record(PhysicalRange.class, "physical_range", "base,size");
        record(
                ProviderAttempt.class,
                "provider_attempt",
                "kind,terminal,reason,producer,diagnostics");
        record(RecoveredCandidate.class, "recovered_candidate", "query,value,evidence,damage");
        record(RecoveryEvidence.class, "recovery_evidence", "method,source,location,status");
        record(
                SourceAttempt.class,
                "source_attempt",
                "scope,sourceKind,detectedFormat,state,reason,sourceByteCount,providerAttempt");
        record(
                SupportObservation.class,
                "support_observation",
                "query,value,method,location,source,supports,dependencyLink");
        record(SupportingFact.class, "supporting_fact", "query,result");
        record(
                ValueCandidate.class,
                "value_candidate",
                "value,evidenceLevel,policySatisfied,evidence");
        record(
                VerificationPolicy.RequireIndependentFamilies.class,
                "verification.require_independent_families",
                "minimum");
        record(
                VerificationPolicy.AllowIndependentRecipes.class,
                "verification.allow_independent_recipes",
                "family,minimum");
        record(
                ViewProvenance.Conversion.class,
                "provenance.conversion",
                "operation,inputOffset,inputLength,outputFormat,outputByteCount,mapping");
        record(
                ViewProvenance.SingleSourcePath.class,
                "provenance.single_source_path",
                "root,source,steps,terminal");
        record(
                ViewProvenance.Contribution.class,
                "provenance.contribution",
                "role,inputProvenance,source");
        record(
                ViewProvenance.CompositeView.class,
                "provenance.composite_view",
                "operation,contributions,terminal");
        record(ViewTerminal.Completed.class, "terminal.completed", "");
        record(ViewTerminal.Failed.class, "terminal.failed", "reason");
        record(
                ArtifactConversionStep.class,
                "artifact_conversion_step",
                "operation,inputOffset,inputLength,outputFormat,outputByteCount");
        record(CoordinateMapping.Exact.class, "mapping.exact", "inputOffset,outputOffset,length");
        record(
                CoordinateMapping.ContainerRangeOnly.class,
                "mapping.container_range_only",
                "inputOffset,inputLength");
        record(
                KernelInput.AndroidBoot.class,
                "input.android_boot",
                "source,target,textImageOffset");
        record(KernelInput.Arm64Image.class, "input.arm64_image", "source,target");
        record(KernelInput.Vmlinux.class, "input.vmlinux", "source,target");
        record(KernelInput.RawBtf.class, "input.raw_btf", "source,target");
        record(KernelInput.SysfsBtf.class, "input.sysfs_btf", "source,target");
        record(KernelInput.SystemMap.class, "input.system_map", "source");
        record(KernelInput.KallsymsText.class, "input.kallsyms_text", "source,space");
        record(KernelInput.ProcKallsyms.class, "input.proc_kallsyms", "source");
        record(KernelInput.RawFdt.class, "input.raw_fdt", "source");
        record(KernelInput.VendorBoot.class, "input.vendor_boot", "source");
        record(KernelInput.Dtbo.class, "input.dtbo", "source");
        record(KernelInput.ElfWithDeviceTrees.class, "input.elf_with_device_trees", "source");
        record(
                ResourceAttempt.class,
                "resource_attempt",
                "root,sourceKind,state,code,sourceOffset,sourceLength,childIndex");
        record(
                ResourceOrigin.class,
                "resource_origin",
                "root,sourceKind,format,sourceOffset,sourceLength,steps,mappings");
        record(
                DeviceTreeChild.class,
                "device_tree_child",
                "input,childIndex,elfOffset,elfTotalSize");
        record(DeviceTreeView.Base.class, "view.base", "baseChild");
        record(DeviceTreeView.Overlay.class, "view.overlay", "baseChild,overlays");
        record(SymbolFilter.class, "symbol_filter", "category,rawLetters");
        record(
                ExtractorBuildIdentity.class,
                "extractor_build_identity",
                "distributionKind,rootCoordinate,version,sourceCommit,sourceTreeState");
        record(CheckedInterval.class, "checked_interval", "start,endExclusive");
        record(ExtractionFailure.class, "extraction_failure", "code,detailCode");
        record(SectionRelativeAddress.class, "section_relative_address", "sectionName,offset");
    }

    /** Registers a record type with its JSON tag and component names. */
    private static void record(Class<?> type, String tag, String fields) {
        String[] names = fields.isEmpty() ? new String[0] : fields.split(",");
        Field[] components = new Field[names.length];
        Class<?>[] parameters = new Class<?>[names.length];
        try {
            for (int i = 0; i < names.length; i++) {
                components[i] = new Field(type.getMethod(names[i]));
                parameters[i] = components[i].getType();
            }
            type.getConstructor(parameters);
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
        Shape shape = new Shape(type, tag, components);
        if (TYPES.put(type, shape) != null || TAGS.put(tag, shape) != null)
            throw new ExceptionInInitializerError("document.duplicate_tag");
    }

    /** Returns the stable wire spelling for an enum value. */
    static String word(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    /** Converts a supported scalar model value to its JSON representation. */
    static Object scalar(Object value) {
        if (value == null
                || value instanceof String
                || value instanceof Boolean
                || value instanceof Integer) return value;
        if (value instanceof UInt64 v) return v.toUnsignedString();
        if (value instanceof Long v) return v.toString();
        if (value instanceof Character v) return v.toString();
        if (value instanceof Enum<?> v) return word(v);
        if (value instanceof StableCode v) return v.value();
        if (value instanceof byte[] v) return Base64.getEncoder().encodeToString(v);
        return NOT_SCALAR;
    }

    static final Object NOT_SCALAR = new Object();

    /** Returns the named model fields used to encode an object as JSON. */
    static Map<String, Object> fields(Object value) {
        LinkedHashMap<String, Object> fields = new LinkedHashMap<>();
        if (value instanceof FactScope.KernelImage) {
            fields.put("node", "scope.kernel_image");
            return fields;
        }
        if (value instanceof ProviderSelection selection) {
            fields.put("node", "provider_selection");
            fields.put("kinds", selection.kinds());
            return fields;
        }
        if (value instanceof FactValue.AddressValue address) {
            fields.put("node", "value.address_value");
            fields.put("value", address.value());
            fields.put("addressSpace", address.addressSpace());
            fields.put("sectionName", address.sectionName());
            return fields;
        }
        Shape shape = TYPES.get(value.getClass());
        if (shape == null) throw new IllegalStateException("document.unsupported_model_node");
        fields.put("node", shape.tag());
        for (Field field : shape.fields()) {
            try {
                fields.put(field.getName(), field.getAccessor().invoke(value));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("document.model_access");
            }
        }
        if (value instanceof FactResult<?> result) fields.put("usable", result.usable());
        if (value instanceof FactAttempt.NoInput) fields.put("state", FactAttempt.State.NO_INPUT);
        return fields;
    }

    /** Request-only tree writer; graph reports use ReportWriter's identity queue instead. */
    static Object tree(Object value, Map<ArtifactSource, String> sources) {
        Object scalar = scalar(value);
        if (scalar != NOT_SCALAR) return scalar;
        if (value instanceof Optional<?> optional) return tree(optional.orElse(null), sources);
        if (value instanceof ArtifactSource source) {
            String id = sources.get(source);
            if (id == null) throw new IllegalStateException("document.unbound_source");
            return Map.of("source", id);
        }
        if (value instanceof OffsetVariable variable) return variable.name();
        if (value instanceof ProviderSelection providers) return tree(providers.kinds(), sources);
        if (value instanceof Collection<?> collection) {
            List<?> ordered =
                    collection instanceof Set<?>
                            ? collection.stream()
                                    .sorted(Comparator.comparing(v -> String.valueOf(scalar(v))))
                                    .collect(
                                            collectingAndThen(
                                                    toList(), Collections::unmodifiableList))
                            : List.copyOf(collection);
            return ordered.stream()
                    .map(item -> tree(item, sources))
                    .collect(collectingAndThen(toList(), Collections::unmodifiableList));
        }
        LinkedHashMap<String, Object> fields = new LinkedHashMap<>();
        fields(value).forEach((key, item) -> fields.put(key, tree(item, sources)));
        return Collections.unmodifiableMap(fields);
    }

    /**
     * Decodes a JSON node as the requested model type and reports errors at the supplied location.
     */
    static Object decode(Object node, Type expected, String at) {
        try {
            return decodeChecked(node, expected, at);
        } catch (DocumentException failure) {
            throw failure;
        } catch (ReflectiveOperationException | IllegalArgumentException failure) {
            throw JsonDocument.bad("request.model_invalid", at);
        }
    }

    /** Decodes a node after checking its expected type and registered model shape. */
    private static Object decodeChecked(Object node, Type expected, String at)
            throws ReflectiveOperationException {
        if (expected instanceof ParameterizedType generic) {
            Type raw = generic.getRawType(), itemType = generic.getActualTypeArguments()[0];
            if (raw == Optional.class)
                return node == null ? Optional.empty() : Optional.of(decode(node, itemType, at));
            if (raw == List.class || raw == Set.class) {
                List<?> list = JsonDocument.array(node, at);
                List<Object> values = new ArrayList<>();
                for (int i = 0; i < list.size(); i++)
                    values.add(decode(list.get(i), itemType, at + "[" + i + "]"));
                if (raw == List.class) return List.copyOf(values);
                Set<Object> set = new LinkedHashSet<>(values);
                if (set.size() != values.size())
                    throw JsonDocument.bad("request.duplicate_value", at);
                return Collections.unmodifiableSet(set);
            }
            throw JsonDocument.bad("request.unsupported_type", at);
        }
        if (!(expected instanceof Class<?> type))
            throw JsonDocument.bad("request.unsupported_type", at);
        if (type == String.class) return JsonDocument.string(node, at);
        if (type == boolean.class || type == Boolean.class) {
            if (!(node instanceof Boolean)) throw JsonDocument.bad("request.boolean", at);
            return node;
        }
        if (type == int.class || type == Integer.class) {
            if (!(node instanceof Integer)) throw JsonDocument.bad("request.integer", at);
            return node;
        }
        if (type == long.class || type == Long.class) {
            String text = JsonDocument.string(node, at);
            if (!text.matches("-?(0|[1-9][0-9]*)")) throw JsonDocument.bad("request.i64", at);
            return Long.parseLong(text);
        }
        if (type == UInt64.class) return UInt64.parse(JsonDocument.string(node, at));
        if (type == Character.class || type == char.class) {
            String text = JsonDocument.string(node, at);
            if (text.length() != 1) throw JsonDocument.bad("request.character", at);
            return text.charAt(0);
        }
        if (type == OffsetVariable.class) return new OffsetVariable(JsonDocument.string(node, at));
        if (type == ProviderSelection.class) {
            List<?> list = JsonDocument.array(node, at);
            if (list.isEmpty()) throw JsonDocument.bad("request.empty_providers", at);
            ProviderKind[] providers = new ProviderKind[list.size()];
            for (int i = 0; i < list.size(); i++)
                providers[i] = (ProviderKind) decode(list.get(i), ProviderKind.class, at);
            if (new HashSet<>(Arrays.asList(providers)).size() != list.size())
                throw JsonDocument.bad("request.duplicate_value", at);
            return ProviderSelection.of(providers);
        }
        if (type.isEnum()) {
            String text = JsonDocument.string(node, at);
            for (Object item : type.getEnumConstants())
                if (word((Enum<?>) item).equals(text)) return item;
            throw JsonDocument.bad("request.enum", at);
        }
        if (type == CodeRoot.class && "sp_el0".equals(node)) return CodeRoot.SystemRegister.SP_EL0;
        if (type.isInstance(node))
            return node; // Typed views inserted by RequestCodec, never JSON class names.
        Map<String, Object> fields = JsonDocument.object(node, at);
        String tag = JsonDocument.string(fields.get("node"), at + ".node");
        if (type == FactScope.class && tag.equals("scope.kernel_image")) {
            JsonDocument.fields(fields, at, "node");
            return FactScope.kernelImage();
        }
        Shape shape = TAGS.get(tag);
        if (shape == null || !type.isAssignableFrom(shape.type()))
            throw JsonDocument.bad("request.node_kind", at);
        Set<String> allowed = new HashSet<>(List.of("node"));
        for (var field : shape.fields()) allowed.add(field.getName());
        if (!allowed.containsAll(fields.keySet()))
            throw JsonDocument.bad("request.unknown_field", at);
        Object[] args = new Object[shape.fields().length];
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            Field field = shape.fields()[i];
            types[i] = field.getType();
            Object input = fields.get(field.getName());
            if (!fields.containsKey(field.getName())) {
                if (field.getType() == ProviderSelection.class) {
                    args[i] = ProviderSelection.allApplicable();
                    continue;
                }
                if (field.getType() == VerificationPolicy.class) {
                    args[i] = new VerificationPolicy.RequireIndependentFamilies(1);
                    continue;
                }
                if (field.getType() == FactScope.class) {
                    args[i] = FactScope.kernelImage();
                    continue;
                }
                if (field.getType() == SymbolFilter.class) {
                    args[i] = SymbolFilter.any();
                    continue;
                }
                if (shape.type() == CodeScope.class && field.getName().equals("callees"))
                    input = List.of();
            }
            args[i] = decode(input, field.getGenericType(), at + "." + field.getName());
        }
        return shape.type().getConstructor(types).newInstance(args);
    }
}
