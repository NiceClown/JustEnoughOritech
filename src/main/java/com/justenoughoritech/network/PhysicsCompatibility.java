package com.justenoughoritech.network;

import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.CharacterRange;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ConvertInstruction;
import java.lang.classfile.instruction.DiscontinuedInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LineNumber;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.LocalVariable;
import java.lang.classfile.instruction.LocalVariableType;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewPrimitiveArrayInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.reflect.AccessFlag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Verifies Oritech reactor and particle accelerator physics via normalized Java 25 {@link ClassFile}
 * method-level SHA-256 fingerprinting. Ignores non-physics methods (init, GUI, sounds, NBT), constant-pool
 * indices, line numbers, local variable debug tables, and StackMapTable frames so unrelated Oritech
 * bugfixes never trigger false incompatibilities.
 */
public final class PhysicsCompatibility {
    public enum Status { VERIFIED, UNVERIFIED_HASH, MISSING_API }

    public record MethodTarget(String classEntry, String methodName, Set<String> acceptedHashes) {
        public MethodTarget {
            acceptedHashes = acceptedHashes == null ? Set.of() : Set.copyOf(acceptedHashes);
        }
    }

    static final String CONTROLLER_CLASS = "rearth.oritech.block.entity.reactor.NuclearReactorControllerBlockEntity";
    static final String ACCELERATOR_LOGIC_CLASS = "rearth.oritech.block.entity.accelerator.AcceleratorParticleLogic";
    static final String CONTROLLER_ENTRY = "rearth/oritech/block/entity/reactor/NuclearReactorControllerBlockEntity.class";

    private static final String FUEL_PORT_ENTRY = "rearth/oritech/block/entity/reactor/ReactorFuelPortEntity.class";
    private static final String COOLANT_PORT_ENTRY = "rearth/oritech/block/entity/reactor/ReactorCoolantAbsorberPortEntity.class";
    private static final String ROD_BLOCK_ENTRY = "rearth/oritech/block/blocks/reactor/ReactorRodBlock.class";
    private static final String ABSORBER_BLOCK_ENTRY = "rearth/oritech/block/blocks/reactor/ReactorAbsorberBlock.class";
    private static final String VENT_BLOCK_ENTRY = "rearth/oritech/block/blocks/reactor/ReactorHeatVentBlock.class";

    private static final String ACCEL_LOGIC_ENTRY = "rearth/oritech/block/entity/accelerator/AcceleratorParticleLogic.class";
    private static final String ACCEL_ENTITY_ENTRY = "rearth/oritech/block/entity/accelerator/ParticleAcceleratorBlockEntity.class";
    private static final String ACCEL_SENSOR_ENTRY = "rearth/oritech/block/entity/accelerator/AcceleratorSensorBlockEntity.class";
    private static final String TACHYON_ENTITY_ENTRY = "rearth/oritech/block/entity/accelerator/TachyonAbsorberBlockEntity.class";
    private static final String ACCEL_RING_ENTRY = "rearth/oritech/block/blocks/accelerator/AcceleratorRingBlock.class";

    /** Reactor physics method targets (identical across Oritech 2.0.0 exp12–exp17). */
    static final List<MethodTarget> REACTOR_TARGETS = List.of(
            target(CONTROLLER_ENTRY, "serverTick", Set.of("46037f7913375b0a90730b66ca72aceaf334784fd6d3bb4ad8d1948c443117cc")),
            target(CONTROLLER_ENTRY, "isDisabled", Set.of("39e68452fe71fda7556c0e475aa98bb20a0eeb15502cc5779d3304aa3f738499")),
            target(CONTROLLER_ENTRY, "disableReactor", Set.of("32f0bd09c2e720dde69cab31b9bcdd28fee35d95ae81516047840c86e7c3b2b1")),
            target(CONTROLLER_ENTRY, "outputEnergy", Set.of("57ee5ef32cdc18e346f9b07dd05722bbb9b30cba3a7194dce61e2cd44595ddcf")),
            target(CONTROLLER_ENTRY, "expandWall", Set.of("3a5f1aa0b01eb77fa1f2a6ad9f6dc03db802850e40d63d26f6540a6a009b4f37")),
            target(FUEL_PORT_ENTRY, "tryConsumeFuel", Set.of("dc7249f17cc776899dabe50b6e006db58c3f24beb5607eefc355128e8f5e74a8")),
            target(COOLANT_PORT_ENTRY, "getAvailableFuel", Set.of("ff076e1605a4464d971b71c87f38f25bc8ca687d69969de34c8fdd9b368275db")),
            target(COOLANT_PORT_ENTRY, "consumeFuel", Set.of("96e5a3ac0a72b45d56591afa2d845d8cdb9e595625af0235b92c0a1353bd9217")),
            target(ROD_BLOCK_ENTRY, "getRodCount", Set.of("33c118f4edd68ea5b7add515bcec6971b69f1544e64da44643e79d7a5c08f7a6")),
            target(ROD_BLOCK_ENTRY, "getInternalPulseCount", Set.of("6719d7d0180cb7c790dab9b92c287fc21828709fc7b88709c174f5c246855f9f")),
            target(ROD_BLOCK_ENTRY, "requiredStackCeiling", Set.of("a5c98ce9feab010af227171434fa17965aa5f952432438993df3d52e5098927a")),
            target(ABSORBER_BLOCK_ENTRY, "requiredStackCeiling", Set.of("c9aa7ff4f0cf8ef272a7481e240f1a5b61699044836adca8cbe41d907935115e")),
            target(VENT_BLOCK_ENTRY, "validForWalls", Set.of("66ad90aeef93adc9069f5dd4d328adc4227146248eb54cc8b3688f5fc0c8f6b3"))
    );

    /** Particle Accelerator physics method targets (supports both exp12–16 and exp17+ bend formulas). */
    static final List<MethodTarget> ACCELERATOR_TARGETS = List.of(
            target(ACCEL_LOGIC_ENTRY, "update", Set.of("d1903dfcc79abf0d4f77f78b9ae07762a1cdbb2e005915a79cd7d271f7b58ce6")),
            target(ACCEL_LOGIC_ENTRY, "calculateCollision", Set.of("feca20f461072dd596fdbb956ef2d1103913909bd100528c37ae168f23593ce0")),
            target(ACCEL_LOGIC_ENTRY, "updateParticleCollision", Set.of("3fd5a2eee83ddcb90065b8e802799a0f5058f7f1a490b426944a90621fea02bc")),
            target(ACCEL_LOGIC_ENTRY, "getGateExitDirection", Set.of("e530c08620dc01434ea407d6a7580bba2fa18511122dfdb8a8cb81dcf95818c4")),
            target(ACCEL_LOGIC_ENTRY, "getMaxGateDist", Set.of("c755fef8a8e360afd49652ccbdf752600f79c5c57b68200b7554053b70248ca1")),
            target(ACCEL_LOGIC_ENTRY, "getRequiredBendDist", Set.of("bfb0383315abb6c5a944a6fe042bb32131fcbe425c74c161d6b7fd1984b8fa48")),
            target(ACCEL_LOGIC_ENTRY, "getParticleBendDist", Set.of(
                    "3772c8981b285d58c297dba5be895f65fbaa04a87b03fd7ca0f48cb7fd9e7ddf", // exp12-16: a + b
                    "9881da9355c9625628a09e0219f52edf757e4da189e2f18c1f60dbe34f5c21c8"  // exp17+: 3*min(a,b)+max(a,b)
            )),
            target(ACCEL_LOGIC_ENTRY, "findNextGate", Set.of("97a4150ef158326349b23edf3e965589ab82ca40d7340194cea339e0113cb4f3")),
            target(ACCEL_ENTITY_ENTRY, "tick", Set.of("624b26336449aeb6756997441ae8ef113eea1c2918692ade7bbb0defce3bfc96")),
            target(ACCEL_ENTITY_ENTRY, "injectParticle", Set.of("aa9f29a9191844884fef05df4054b9bae50f89066b12039b788b26e7a33bbfb9")),
            target(ACCEL_ENTITY_ENTRY, "onParticleCollided", Set.of("9bcb4a3f7d998667a65a2ad4c84d422e6509604deae397423e3c41132da87299")),
            target(ACCEL_ENTITY_ENTRY, "createCollisionParticles", Set.of("3eaa689200ef375f3a107ac7269798502a50655020bb1a9900ca7d6b61ab68ec")),
            target(ACCEL_ENTITY_ENTRY, "tryCraftResult", Set.of("656572ab7033fdf83ad9805df7a4485bca7b129155f15cdbe02ecc046f87469d")),
            target(ACCEL_ENTITY_ENTRY, "handleParticleBlockCollision", Set.of(
                    "5be77c508a1f4c3ab54fc9d483a5895fb6b3c894fb9034773d87e1e0fe916169", // exp12-16
                    "8223914b88057139693acdd311644ae3f5f1601ea433149d3a524be36718d460"  // exp17+
            )),
            target(ACCEL_ENTITY_ENTRY, "handleParticleMotorInteraction", Set.of("6dcbb803b1e0cedff9ad9f9c6dca75a89261924bb0677ec42822a79f01097810")),
            target(ACCEL_SENSOR_ENTRY, "measureParticle", Set.of("f843fb9b701d0099b3c3a0a79adc992895833b44e041dc9f06f9fd28698ff431")),
            target(ACCEL_SENSOR_ENTRY, "getComparatorOutput", Set.of("7d5212cd4af77ce1177269dcec4f2ec2cff94914ab90ff0ed188dcff378ebd87")),
            target(TACHYON_ENTITY_ENTRY, "onParticleCollided", Set.of("8ffbb1dbe9d6265e0463519ff89d9971bc5c56a713558cfcf40ec607688e5ab7")),
            target(ACCEL_RING_ENTRY, "neighborChanged", Set.of("ab6c8d4924910f7f6f967251cb060ba260663428c74181232d6626cfd373cec1"))
    );

    private PhysicsCompatibility() {}

    private static MethodTarget target(String classEntry, String methodName, Set<String> hashes) {
        return new MethodTarget(classEntry, methodName, hashes);
    }

    static List<MethodTarget> reactorTargets() { return REACTOR_TARGETS; }
    static List<MethodTarget> acceleratorTargets() { return ACCELERATOR_TARGETS; }

    public static Status checkReactor() {
        try {
            ClassLoader loader = resolveLoader(CONTROLLER_CLASS,
                    Thread.currentThread().getContextClassLoader(),
                    PhysicsCompatibility.class.getClassLoader());
            return checkTargets(loader, REACTOR_TARGETS);
        } catch (Exception | LinkageError exception) {
            return Status.MISSING_API;
        }
    }

    public static Status checkAccelerator() {
        try {
            ClassLoader loader = resolveLoader(ACCELERATOR_LOGIC_CLASS,
                    Thread.currentThread().getContextClassLoader(),
                    PhysicsCompatibility.class.getClassLoader());
            return checkTargets(loader, ACCELERATOR_TARGETS);
        } catch (Exception | LinkageError exception) {
            return Status.MISSING_API;
        }
    }

    public static boolean matchesExp12() {
        return checkReactor() == Status.VERIFIED;
    }

    public static boolean matchesReactorPhysics() {
        return checkReactor() == Status.VERIFIED;
    }

    public static boolean matchesAcceleratorPhysics() {
        return checkAccelerator() == Status.VERIFIED;
    }

    static boolean matchesExp12(ClassLoader loader) {
        return checkTargets(loader, REACTOR_TARGETS) == Status.VERIFIED;
    }

    static Status checkReactor(ClassLoader loader) {
        return checkTargets(loader, REACTOR_TARGETS);
    }

    static Status checkAccelerator(ClassLoader loader) {
        return checkTargets(loader, ACCELERATOR_TARGETS);
    }

    static Status checkTargets(ClassLoader loader, List<MethodTarget> targets) {
        if (loader == null || targets == null || targets.isEmpty()) return Status.MISSING_API;
        try {
            var parsedCache = new HashMap<String, ClassModel>();
            boolean hashMismatch = false;
            for (MethodTarget target : targets) {
                ClassModel model = parsedCache.get(target.classEntry());
                if (model == null) {
                    try (InputStream stream = loader.getResourceAsStream(target.classEntry())) {
                        if (stream == null) return Status.MISSING_API;
                        model = ClassFile.of().parse(stream.readAllBytes());
                        parsedCache.put(target.classEntry(), model);
                    }
                }
                String actual = hashNormalizedMethods(model, target.methodName());
                if (actual == null) return Status.MISSING_API;
                if (target.acceptedHashes().isEmpty() || !target.acceptedHashes().contains(actual)) {
                    hashMismatch = true;
                }
            }
            return hashMismatch ? Status.UNVERIFIED_HASH : Status.VERIFIED;
        } catch (Exception | LinkageError exception) {
            return Status.MISSING_API;
        }
    }

    /**
     * Computes a deterministic SHA-256 fingerprint over all overloads of {@code methodName} in {@code model},
     * normalized symbolically so constant-pool indices, line numbers, local variable debug info, and stack maps
     * do not affect the hash. Returns {@code null} if no method with {@code methodName} exists in the class.
     */
    static String hashNormalizedMethods(ClassModel model, String methodName) {
        List<MethodModel> matching = new ArrayList<>();
        for (MethodModel method : model.methods()) {
            if (method.methodName().stringValue().equals(methodName)) {
                matching.add(method);
            }
        }
        if (matching.isEmpty()) return null;
        matching.sort(Comparator.comparing(m -> m.methodTypeSymbol().descriptorString()));
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            for (MethodModel method : matching) {
                feed(sha, "M:" + method.methodName().stringValue()
                        + ":" + method.methodTypeSymbol().descriptorString()
                        + ":static=" + method.flags().has(AccessFlag.STATIC));
                var codeOpt = method.code();
                if (codeOpt.isPresent()) {
                    hashCodeModel(sha, codeOpt.get());
                } else {
                    feed(sha, "NO_CODE");
                }
            }
            return HexFormat.of().formatHex(sha.digest());
        } catch (Exception e) {
            throw new IllegalStateException("Could not hash normalized method " + methodName, e);
        }
    }

    private static void hashCodeModel(MessageDigest sha, CodeModel code) {
        var labelIds = new HashMap<Label, Integer>();
        for (CodeElement element : code.elementList()) {
            switch (element) {
                case LineNumber ignored -> {}
                case LocalVariable ignored -> {}
                case LocalVariableType ignored -> {}
                case CharacterRange ignored -> {}
                case LabelTarget target -> feed(sha, "L:" + labelId(labelIds, target.label()));
                case ExceptionCatch ec -> feed(sha, "EX:"
                        + (ec.catchType().isPresent() ? ec.catchType().get().asInternalName() : "*")
                        + ":" + labelId(labelIds, ec.tryStart())
                        + ":" + labelId(labelIds, ec.tryEnd())
                        + ":" + labelId(labelIds, ec.handler()));
                case FieldInstruction fi -> feed(sha, fi.opcode().name() + ":"
                        + fi.owner().asInternalName() + "." + fi.name().stringValue()
                        + ":" + fi.type().stringValue());
                case InvokeInstruction ii -> feed(sha, ii.opcode().name() + ":"
                        + ii.owner().asInternalName() + "." + ii.name().stringValue()
                        + ii.type().stringValue() + ":if=" + ii.isInterface());
                case InvokeDynamicInstruction idi -> {
                    var bsm = idi.bootstrapMethod();
                    StringBuilder sb = new StringBuilder();
                    sb.append(idi.opcode().name()).append(':')
                            .append(idi.name().stringValue()).append(':')
                            .append(idi.type().stringValue()).append(':')
                            .append(bsm.kind()).append(':')
                            .append(bsm.owner().descriptorString()).append('.')
                            .append(bsm.methodName()).append(bsm.invocationType().descriptorString());
                    for (var arg : idi.bootstrapArgs()) {
                        sb.append('|').append(arg.toString());
                    }
                    feed(sha, sb.toString());
                }
                case BranchInstruction bi -> feed(sha, bi.opcode().name() + "->" + labelId(labelIds, bi.target()));
                case LookupSwitchInstruction lsi -> {
                    StringBuilder sb = new StringBuilder("LSW:def=").append(labelId(labelIds, lsi.defaultTarget()));
                    for (var c : lsi.cases()) {
                        sb.append('|').append(c.caseValue()).append("->").append(labelId(labelIds, c.target()));
                    }
                    feed(sha, sb.toString());
                }
                case TableSwitchInstruction tsi -> {
                    StringBuilder sb = new StringBuilder("TSW:")
                            .append(tsi.lowValue()).append("..").append(tsi.highValue())
                            .append(":def=").append(labelId(labelIds, tsi.defaultTarget()));
                    for (var c : tsi.cases()) {
                        sb.append('|').append(c.caseValue()).append("->").append(labelId(labelIds, c.target()));
                    }
                    feed(sha, sb.toString());
                }
                case ConstantInstruction ci -> {
                    Object val = ci.constantValue();
                    feed(sha, "CONST:" + (val == null ? "null" : val.getClass().getName() + "=" + val));
                }
                case TypeCheckInstruction tci -> feed(sha, tci.opcode().name() + ":" + tci.type().asInternalName());
                case NewObjectInstruction noi -> feed(sha, "NEW:" + noi.className().asInternalName());
                case NewReferenceArrayInstruction nrai -> feed(sha, "NEWARR:" + nrai.componentType().asInternalName());
                case NewPrimitiveArrayInstruction npai -> feed(sha, "NEWPARR:" + npai.typeKind().name());
                case NewMultiArrayInstruction nmai -> feed(sha, "NEWMARR:" + nmai.arrayType().asInternalName() + ":" + nmai.dimensions());
                case IncrementInstruction inc -> feed(sha, "IINC:" + inc.slot() + ":" + inc.constant());
                case LoadInstruction li -> feed(sha, "LD:" + li.typeKind().name() + ":" + li.slot());
                case StoreInstruction si -> feed(sha, "ST:" + si.typeKind().name() + ":" + si.slot());
                case ConvertInstruction conv -> feed(sha, "CVT:" + conv.fromType().name() + "->" + conv.toType().name());
                case DiscontinuedInstruction.JsrInstruction jsr -> feed(sha, "JSR->" + labelId(labelIds, jsr.target()));
                case DiscontinuedInstruction.RetInstruction ret -> feed(sha, "RET:" + ret.slot());
                case Instruction ins -> feed(sha, "OP:" + ins.opcode().name());
                default -> {}
            }
        }
    }

    private static int labelId(Map<Label, Integer> map, Label label) {
        return map.computeIfAbsent(label, ignored -> map.size());
    }

    private static void feed(MessageDigest sha, String token) {
        sha.update(token.getBytes(StandardCharsets.UTF_8));
        sha.update((byte) '\n');
    }

    static ClassLoader resolveControllerLoader(ClassLoader primary, ClassLoader fallback) throws ClassNotFoundException {
        return resolveLoader(CONTROLLER_CLASS, primary, fallback);
    }

    static ClassLoader resolveLoader(String probeClass, ClassLoader primary, ClassLoader fallback)
            throws ClassNotFoundException {
        if (primary != null) {
            try {
                return Class.forName(probeClass, false, primary).getClassLoader();
            } catch (ClassNotFoundException ignored) {
                // Fall back to the mod classloader when invoked from a thread without NeoForge's TCCL.
            }
        }
        return Class.forName(probeClass, false, fallback).getClassLoader();
    }

    /** Utility used by build/test tooling to inspect normalized method hashes for a given classloader. */
    static Map<String, String> computeTargetHashes(ClassLoader loader, List<MethodTarget> targets) {
        var out = new LinkedHashMap<String, String>();
        var parsedCache = new HashMap<String, ClassModel>();
        for (MethodTarget target : targets) {
            String key = target.classEntry() + "#" + target.methodName();
            try {
                ClassModel model = parsedCache.get(target.classEntry());
                if (model == null) {
                    try (InputStream stream = loader.getResourceAsStream(target.classEntry())) {
                        if (stream == null) {
                            out.put(key, null);
                            continue;
                        }
                        model = ClassFile.of().parse(stream.readAllBytes());
                        parsedCache.put(target.classEntry(), model);
                    }
                }
                out.put(key, hashNormalizedMethods(model, target.methodName()));
            } catch (Exception e) {
                out.put(key, null);
            }
        }
        return out;
    }
}
