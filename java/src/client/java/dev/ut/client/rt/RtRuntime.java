package dev.ut.client.rt;

import dev.ut.client.render.RtApi;
import dev.ut.client.render.RtBridge;
import dev.ut.client.render.VehicleRenderer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.system.MemoryUtil.*;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK11.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
import static org.lwjgl.vulkan.VK11.vkGetPhysicalDeviceProperties2;
import static org.lwjgl.vulkan.VK12.VK_API_VERSION_1_2;
import static org.lwjgl.vulkan.VK12.VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT;
import static org.lwjgl.vulkan.VK12.VK_MEMORY_ALLOCATE_DEVICE_ADDRESS_BIT;
import static org.lwjgl.vulkan.VK12.VK_STRUCTURE_TYPE_BUFFER_DEVICE_ADDRESS_INFO;
import static org.lwjgl.vulkan.VK12.VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_FLAGS_INFO;
import static org.lwjgl.vulkan.VK12.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES;
import static org.lwjgl.vulkan.VK12.vkGetBufferDeviceAddress;

import VkAccelerationStructureBuildGeometryInfoKHR;
import VkDevice;
import VkInstance;
import VkPhysicalDevice;
import VkPhysicalDeviceMemoryProperties;
import VkQueue;

import static org.lwjgl.vulkan.KHRAccelerationStructure.*;
import static org.lwjgl.vulkan.KHRRayTracingPipeline.*;

/**
 * Real hardware ray tracing for the vehicle layer (session 3, Team G),
 * built on Vulkan's VK_KHR_ray_tracing_pipeline — the same API family
 * RTX GPUs accelerate with RT cores. This is NOT a screen-space shader
 * approximation: rays are traced against acceleration structures built
 * from the exact triangles the rasterizer draws.
 *
 * Pipeline: per-definition BLAS (built once from
 * {@link VehicleRenderer#captureModel}), a per-frame TLAS from the
 * live synced vehicles, shadow rays toward the sun, and one reflection
 * bounce on glass. Output is read back and composited over the raster
 * world by {@link RtBridge}.
 *
 * Loaded reflectively by RtBridge; this class is only ever touched
 * when the LWJGL Vulkan bindings are present. On any failure the
 * renderer falls back to plain raster drawing.
 */
public final class RtRuntime implements RtApi {

    private static final String[] REQUIRED_EXTS = {
            "VK_KHR_ray_tracing_pipeline",
            "VK_KHR_acceleration_structure",
            "VK_KHR_deferred_host_operations",
    };
    private static final int MAX_DEFS = 16;
    private static final int MAX_INSTANCES = 1024;
    private static final int GROUND_DEF = 11;

    // detection results
    private boolean detectDone;
    private boolean found;
    private String chosenName = "";
    private final List<String> report = new ArrayList<>();

    // Vulkan state
    private VkInstance instance;
    private VkPhysicalDevice physical;
    private VkDevice device;
    private VkQueue queue;
    private int queueFamily;
    private VkPhysicalDeviceMemoryProperties memProps;
    private long cmdPool;
    private long fence;

    // geometry
    private final int[] defTriOff = new int[MAX_DEFS];
    private final int[] defVertOff = new int[MAX_DEFS]; // in floats
    private final int[] defTriCount = new int[MAX_DEFS];
    private final String[] defIds = new String[MAX_DEFS];
    private int defCount;
    private long vertBuffer, vertMemory, vertAddr;
    private long attrBuffer, attrMemory;
    private long[] blas = new long[0];
    private long[] blasAddr = new long[0];
    private long[] blasBuffer = new long[0];
    private long[] blasMemory = new long[0];
    private long tlas, tlasBuffer, tlasMemory, tlasAddr;
    private long instBuffer, instMemory;
    private ByteBuffer instMapped;
    private long scratchBuffer, scratchMemory, scratchAddr;
    private long uboBuffer, uboMemory;
    private ByteBuffer uboMapped;

    // pipeline
    private long descLayout, descPool, descSet;
    private long pipelineLayout, pipeline;
    private long sbtBuffer, sbtMemory;
    private VkStridedDeviceAddressRegionKHR.Buffer sbtRegions;

    // output image (recreated on resize)
    private long image, imageMemory, imageView;
    private long readBuffer, readMemory;
    private int imgW, imgH;
    private boolean initialized;
    private boolean failed;

    // ------------------------------------------------------------------
    // Detection (instance-level only; safe to run anywhere)
    // ------------------------------------------------------------------

    @Override
    public synchronized List<String> detect() {
        if (detectDone) return List.copyOf(report);
        detectDone = true;
        try (MemoryStack stack = stackPush()) {
            VkInstance inst = createInstance(stack);
            try {
                report.add("Vulkan インスタンス作成: 成功");
                IntBuffer count = stack.mallocInt(1);
                vkEnumeratePhysicalDevices(inst, count, null);
                int n = count.get(0);
                report.add("物理デバイス数: " + n);
                PointerBuffer devs = stack.mallocPointer(n);
                vkEnumeratePhysicalDevices(inst, count, devs);
                int bestScore = -1;
                for (int i = 0; i < n; i++) {
                    VkPhysicalDevice pd = new VkPhysicalDevice(devs.get(i), inst);
                    VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(stack);
                    vkGetPhysicalDeviceProperties(pd, props);
                    String name = props.deviceNameString();
                    List<String> exts = deviceExtensions(stack, pd);
                    boolean rt = exts.containsAll(List.of(REQUIRED_EXTS));
                    report.add("デバイス[" + i + "]: " + name
                            + " (type=" + typeName(props.deviceType())
                            + ", vendor=0x" + Integer.toHexString(props.vendorID()) + ")");
                    for (String req : REQUIRED_EXTS) {
                        report.add("  " + req + ": " + (exts.contains(req) ? "あり" : "なし"));
                    }
                    int score = (rt ? 100 : 0) + switch (props.deviceType()) {
                        case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> 40;
                        case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> 20;
                        case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> 10;
                        default -> 0;
                    };
                    if (rt && score > bestScore) {
                        bestScore = score;
                        found = true;
                        chosenName = name;
                    }
                }
                report.add(found
                        ? "RT 対応デバイス: " + chosenName
                        : "RT 対応デバイスが見つかりません（通常描画にフォールバックします）");
            } finally {
                vkDestroyInstance(inst, null);
            }
        } catch (Throwable t) {
            report.add("Vulkan 検出に失敗: " + t);
            found = false;
        }
        return List.copyOf(report);
    }

    @Override
    public boolean rtDeviceFound() {
        if (!detectDone) detect();
        return found;
    }

    @Override
    public String deviceName() {
        return chosenName;
    }

    private static String typeName(int t) {
        return switch (t) {
            case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> "DiscreteGPU";
            case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> "IntegratedGPU";
            case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> "VirtualGPU";
            case VK_PHYSICAL_DEVICE_TYPE_CPU -> "CPU";
            default -> "Other";
        };
    }

    private static VkInstance createInstance(MemoryStack stack) {
        VkApplicationInfo app = VkApplicationInfo.calloc(stack)
                .sType(VK_STRUCTURE_TYPE_APPLICATION_INFO)
                .pApplicationName(stack.UTF8("ultimate-transportation-rt"))
                .apiVersion(VK_API_VERSION_1_2);
        VkInstanceCreateInfo ci = VkInstanceCreateInfo.calloc(stack)
                .sType(VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO)
                .pApplicationInfo(app);
        PointerBuffer pp = stack.mallocPointer(1);
        check(vkCreateInstance(ci, null, pp), "vkCreateInstance");
        return new VkInstance(pp.get(0), ci);
    }

    private static List<String> deviceExtensions(MemoryStack stack, VkPhysicalDevice pd) {
        IntBuffer count = stack.mallocInt(1);
        vkEnumerateDeviceExtensionProperties(pd, (ByteBuffer) null, count, null);
        VkExtensionProperties.Buffer exts = VkExtensionProperties.calloc(count.get(0), stack);
        vkEnumerateDeviceExtensionProperties(pd, (ByteBuffer) null, count, exts);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < count.get(0); i++) out.add(exts.get(i).extensionNameString());
        return out;
    }

    private static void check(int result, String what) {
        if (result != VK_SUCCESS) throw new RuntimeException(what + " failed: VkResult " + result);
    }

    // ------------------------------------------------------------------
    // Initialisation (lazy, on first frame)
    // ------------------------------------------------------------------

    private void init() {
        if (initialized || failed) return;
        try {
            initInternal();
            initialized = true;
        } catch (Throwable t) {
            failed = true;
            System.err.println("[UT-RT] initialisation failed, RT disabled: " + t);
            t.printStackTrace();
            shutdown();
        }
    }

    private void initInternal() {
        try (MemoryStack stack = stackPush()) {
            instance = createInstance(stack);
            // pick the best RT-capable physical device
            IntBuffer count = stack.mallocInt(1);
            vkEnumeratePhysicalDevices(instance, count, null);
            PointerBuffer devs = stack.mallocPointer(count.get(0));
            vkEnumeratePhysicalDevices(instance, count, devs);
            int bestScore = -1;
            for (int i = 0; i < count.get(0); i++) {
                VkPhysicalDevice pd = new VkPhysicalDevice(devs.get(i), instance);
                VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(stack);
                vkGetPhysicalDeviceProperties(pd, props);
                List<String> exts = deviceExtensions(stack, pd);
                if (!exts.containsAll(List.of(REQUIRED_EXTS))) continue;
                int score = switch (props.deviceType()) {
                    case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> 40;
                    case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> 20;
                    case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> 10;
                    default -> 0;
                };
                if (score > bestScore) {
                    bestScore = score;
                    physical = pd;
                    chosenName = props.deviceNameString();
                }
            }
            if (physical == null) throw new RuntimeException("no ray-tracing capable Vulkan device");
            found = true;
            memProps = VkPhysicalDeviceMemoryProperties.calloc();
            vkGetPhysicalDeviceMemoryProperties(physical, memProps);

            // queue family with compute (trace rays run on compute-capable queues)
            IntBuffer qCount = stack.mallocInt(1);
            vkGetPhysicalDeviceQueueFamilyProperties(physical, qCount, null);
            VkQueueFamilyProperties.Buffer qProps = VkQueueFamilyProperties.calloc(qCount.get(0), stack);
            vkGetPhysicalDeviceQueueFamilyProperties(physical, qCount, qProps);
            queueFamily = -1;
            for (int i = 0; i < qCount.get(0); i++) {
                int flags = qProps.get(i).queueFlags();
                if ((flags & VK_QUEUE_COMPUTE_BIT) != 0 && (flags & VK_QUEUE_GRAPHICS_BIT) != 0) {
                    queueFamily = i;
                    break;
                }
                if ((flags & VK_QUEUE_COMPUTE_BIT) != 0 && queueFamily < 0) queueFamily = i;
            }
            if (queueFamily < 0) throw new RuntimeException("no compute queue family");

            // logical device with the RT feature chain
            VkPhysicalDeviceVulkan12Features f12 = VkPhysicalDeviceVulkan12Features.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES)
                    .bufferDeviceAddress(true)
                    .descriptorIndexing(true);
            VkPhysicalDeviceAccelerationStructureFeaturesKHR fAs =
                    VkPhysicalDeviceAccelerationStructureFeaturesKHR.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ACCELERATION_STRUCTURE_FEATURES_KHR)
                            .accelerationStructure(true);
            VkPhysicalDeviceRayTracingPipelineFeaturesKHR fRt =
                    VkPhysicalDeviceRayTracingPipelineFeaturesKHR.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_RAY_TRACING_PIPELINE_FEATURES_KHR)
                            .rayTracingPipeline(true);
            f12.pNext(fAs.address());
            fAs.pNext(fRt.address());
            VkDeviceQueueCreateInfo.Buffer qci = VkDeviceQueueCreateInfo.calloc(1, stack);
            qci.get(0)
                    .sType(VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO)
                    .queueFamilyIndex(queueFamily)
                    .pQueuePriorities(stack.floats(1.0f));
            PointerBuffer extNames = stack.mallocPointer(4);
            extNames.put(stack.UTF8("VK_KHR_ray_tracing_pipeline"));
            extNames.put(stack.UTF8("VK_KHR_acceleration_structure"));
            extNames.put(stack.UTF8("VK_KHR_deferred_host_operations"));
            extNames.put(stack.UTF8("VK_KHR_spirv_1_4"));
            extNames.flip();
            VkDeviceCreateInfo dci = VkDeviceCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO)
                    .pQueueCreateInfos(qci)
                    .ppEnabledExtensionNames(extNames)
                    .pNext(f12.address());
            PointerBuffer pp = stack.mallocPointer(1);
            check(vkCreateDevice(physical, dci, null, pp), "vkCreateDevice");
            device = new VkDevice(pp.get(0), physical, dci);
            PointerBuffer qp = stack.mallocPointer(1);
            vkGetDeviceQueue(device, queueFamily, 0, qp);
            queue = new VkQueue(qp.get(0), device);

            VkCommandPoolCreateInfo poolCi = VkCommandPoolCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO)
                    .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT)
                    .queueFamilyIndex(queueFamily);
            LongBuffer lb = stack.mallocLong(1);
            check(vkCreateCommandPool(device, poolCi, null, lb), "vkCreateCommandPool");
            cmdPool = lb.get(0);
            VkFenceCreateInfo fenceCi = VkFenceCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_FENCE_CREATE_INFO);
            check(vkCreateFence(device, fenceCi, null, lb), "vkCreateFence");
            fence = lb.get(0);
        }
        buildGeometry();
        buildPipeline();
    }

    // ------------------------------------------------------------------
    // Buffer helpers
    // ------------------------------------------------------------------

    private record Buf(long buffer, long memory) {}

    private int findMemoryType(int typeFilter, int props) {
        for (int i = 0; i < memProps.memoryTypeCount(); i++) {
            if ((typeFilter & (1 << i)) != 0
                    && (memProps.memoryTypes(i).propertyFlags() & props) == props) {
                return i;
            }
        }
        throw new RuntimeException("no suitable memory type");
    }

    private Buf createBuffer(long size, int usage, int memPropsWanted, boolean deviceAddress) {
        try (MemoryStack stack = stackPush()) {
            VkBufferCreateInfo ci = VkBufferCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO)
                    .size(size)
                    .usage(usage)
                    .sharingMode(VK_SHARING_MODE_EXCLUSIVE);
            LongBuffer lb = stack.mallocLong(1);
            check(vkCreateBuffer(device, ci, null, lb), "vkCreateBuffer");
            long buffer = lb.get(0);
            VkMemoryRequirements req = VkMemoryRequirements.calloc(stack);
            vkGetBufferMemoryRequirements(device, buffer, req);
            VkMemoryAllocateFlagsInfo flagsInfo = null;
            if (deviceAddress) {
                flagsInfo = VkMemoryAllocateFlagsInfo.calloc(stack)
                        .sType(VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_FLAGS_INFO)
                        .flags(VK_MEMORY_ALLOCATE_DEVICE_ADDRESS_BIT);
            }
            VkMemoryAllocateInfo ai = VkMemoryAllocateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
                    .allocationSize(req.size())
                    .memoryTypeIndex(findMemoryType(req.memoryTypeBits(), memPropsWanted));
            if (flagsInfo != null) ai.pNext(flagsInfo.address());
            check(vkAllocateMemory(device, ai, null, lb), "vkAllocateMemory");
            long memory = lb.get(0);
            vkBindBufferMemory(device, buffer, memory, 0);
            return new Buf(buffer, memory);
        }
    }

    private long bufferAddress(long buffer) {
        try (MemoryStack stack = stackPush()) {
            VkBufferDeviceAddressInfo info = VkBufferDeviceAddressInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_BUFFER_DEVICE_ADDRESS_INFO)
                    .buffer(buffer);
            return vkGetBufferDeviceAddress(device, info);
        }
    }

    private ByteBuffer map(long memory, long size) {
        PointerBuffer pp = memAllocPointer(1);
        try {
            check(vkMapMemory(device, memory, 0, size, 0, pp), "vkMapMemory");
            return memByteBuffer(pp.get(0), (int) size);
        } finally {
            memFree(pp);
        }
    }

    /** Runs {@code record} in a one-time command buffer and waits. */
    private void oneTime(java.util.function.Consumer<VkCommandBuffer> record) {
        try (MemoryStack stack = stackPush()) {
            VkCommandBufferAllocateInfo ai = VkCommandBufferAllocateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO)
                    .commandPool(cmdPool)
                    .level(VK_COMMAND_BUFFER_LEVEL_PRIMARY)
                    .commandBufferCount(1);
            PointerBuffer pp = stack.mallocPointer(1);
            check(vkAllocateCommandBuffers(device, ai, pp), "vkAllocateCommandBuffers");
            VkCommandBuffer cmd = new VkCommandBuffer(pp.get(0), device);
            VkCommandBufferBeginInfo bi = VkCommandBufferBeginInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO)
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
            check(vkBeginCommandBuffer(cmd, bi), "vkBeginCommandBuffer");
            record.accept(cmd);
            check(vkEndCommandBuffer(cmd), "vkEndCommandBuffer");
            VkSubmitInfo si = VkSubmitInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_SUBMIT_INFO)
                    .pCommandBuffers(pp);
            vkResetFences(device, stack.longs(fence));
            check(vkQueueSubmit(queue, si, fence), "vkQueueSubmit");
            vkWaitForFences(device, stack.longs(fence), true, Long.MAX_VALUE);
            vkFreeCommandBuffers(device, cmdPool, pp);
        }
    }

    // ------------------------------------------------------------------
    // Geometry: capture the rasterizer's triangles, build BLAS per type
    // ------------------------------------------------------------------

    private void buildGeometry() {
        // Order fixed: indices 0..10 are the vehicle definitions, 11 ground.
        String[] order = {
                "ut:city_car", "ut:taxi", "ut:city_bus", "ut:freight_truck",
                "ut:commuter_train_front", "ut:commuter_train_car", "ut:shinkansen_front",
                "ut:tram", "ut:maglev_shinkansen", "ut:small_plane", "ut:ferry"};
        List<Float> allVerts = new ArrayList<>();
        List<Float> allAttrs = new ArrayList<>();
        List<List<Float>> perDefVerts = new ArrayList<>();
        for (String id : order) {
            VehicleRenderer.CapturedModel m = VehicleRenderer.captureModel(id);
            if (m == null) throw new RuntimeException("no captured model for " + id);
            int idx = defCount++;
            defIds[idx] = id;
            defTriOff[idx] = allAttrs.size() / 4;
            defVertOff[idx] = allVerts.size();
            defTriCount[idx] = m.triangles();
            List<Float> dv = new ArrayList<>(m.positions().length);
            for (float f : m.positions()) {
                dv.add(f);
                allVerts.add(f);
            }
            perDefVerts.add(dv);
            float[] cols = m.colors();
            for (int t = 0; t < m.triangles(); t++) {
                float r = cols[t * 4], g = cols[t * 4 + 1], b = cols[t * 4 + 2], a = cols[t * 4 + 3];
                int rgb = ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
                float flag = VehicleRenderer.isEmissiveColor(rgb) ? 2f : (a < 0.99f ? 1f : 0f);
                allAttrs.add(r);
                allAttrs.add(g);
                allAttrs.add(b);
                allAttrs.add(flag);
            }
        }
        // Ground plane as def 11 (two big triangles, local XZ plane).
        {
            int idx = defCount++;
            defIds[idx] = "<ground>";
            defTriOff[idx] = allAttrs.size() / 4;
            defVertOff[idx] = allVerts.size();
            defTriCount[idx] = 2;
            float[] gv = {-400, 0, -400, 400, 0, -400, 400, 0, 400,
                          -400, 0, -400, 400, 0, 400, -400, 0, 400};
            List<Float> dv = new ArrayList<>(gv.length);
            for (float f : gv) {
                dv.add(f);
                allVerts.add(f);
            }
            perDefVerts.add(dv);
            for (int t = 0; t < 2; t++) {
                allAttrs.add(0.36f);
                allAttrs.add(0.50f);
                allAttrs.add(0.30f);
                allAttrs.add(0f);
            }
        }

        long vertBytes = (long) allVerts.size() * 4;
        Buf vb = createBuffer(vertBytes,
                VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT
                        | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT
                        | VK_BUFFER_USAGE_ACCELERATION_STRUCTURE_BUILD_INPUT_READ_ONLY_BIT_KHR,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, true);
        vertBuffer = vb.buffer();
        vertMemory = vb.memory();
        vertAddr = bufferAddress(vertBuffer);
        ByteBuffer dst = map(vertMemory, vertBytes);
        for (int i = 0; i < allVerts.size(); i++) dst.putFloat(i * 4, allVerts.get(i));
        vkUnmapMemory(device, vertMemory);

        long attrBytes = (long) allAttrs.size() * 4;
        Buf ab = createBuffer(attrBytes, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, false);
        attrBuffer = ab.buffer();
        attrMemory = ab.memory();
        ByteBuffer adst = map(attrMemory, attrBytes);
        for (int i = 0; i < allAttrs.size(); i++) adst.putFloat(i * 4, allAttrs.get(i));
        vkUnmapMemory(device, attrMemory);

        // BLAS per def + TLAS storage + scratch, sized from build queries.
        blas = new long[defCount];
        blasAddr = new long[defCount];
        blasBuffer = new long[defCount];
        blasMemory = new long[defCount];
        long maxScratch = 0;
        long[] sizes = new long[defCount];
        try (MemoryStack stack = stackPush()) {
            for (int d = 0; d < defCount; d++) {
                VkAccelerationStructureBuildSizesInfoKHR sz =
                        VkAccelerationStructureBuildSizesInfoKHR.calloc(stack)
                                .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_BUILD_SIZES_INFO_KHR);
                vkGetAccelerationStructureBuildSizesKHR(device,
                        VK_ACCELERATION_STRUCTURE_BUILD_TYPE_DEVICE_KHR,
                        blasBuildInfo(stack, d, 0), stack.ints(defTriCount[d]), sz);
                sizes[d] = sz.accelerationStructureSize();
                maxScratch = Math.max(maxScratch, sz.buildScratchSize());
            }
            // TLAS sized for MAX_INSTANCES.
            VkAccelerationStructureBuildSizesInfoKHR tsz =
                    VkAccelerationStructureBuildSizesInfoKHR.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_BUILD_SIZES_INFO_KHR);
            vkGetAccelerationStructureBuildSizesKHR(device,
                    VK_ACCELERATION_STRUCTURE_BUILD_TYPE_DEVICE_KHR,
                    tlasBuildInfo(stack, 0, 0), stack.ints(MAX_INSTANCES), tsz);
            maxScratch = Math.max(maxScratch, tsz.buildScratchSize());
            Buf tb = createBuffer(tsz.accelerationStructureSize(),
                    VK_BUFFER_USAGE_ACCELERATION_STRUCTURE_STORAGE_BIT_KHR
                            | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT,
                    VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, true);
            tlasBuffer = tb.buffer();
            tlasMemory = tb.memory();
            try (MemoryStack stack2 = stackPush()) {
                VkAccelerationStructureCreateInfoKHR ci =
                        VkAccelerationStructureCreateInfoKHR.calloc(stack2)
                                .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_CREATE_INFO_KHR)
                                .buffer(tlasBuffer)
                                .size(tsz.accelerationStructureSize())
                                .type(VK_ACCELERATION_STRUCTURE_TYPE_TOP_LEVEL_KHR);
                LongBuffer lb = stack2.mallocLong(1);
                check(vkCreateAccelerationStructureKHR(device, ci, null, lb), "create TLAS");
                tlas = lb.get(0);
                VkAccelerationStructureDeviceAddressInfoKHR ai =
                        VkAccelerationStructureDeviceAddressInfoKHR.calloc(stack2)
                                .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_DEVICE_ADDRESS_INFO_KHR)
                                .accelerationStructure(tlas);
                tlasAddr = vkGetAccelerationStructureDeviceAddressKHR(device, ai);
            }
        }
        Buf sb = createBuffer(Math.max(maxScratch, 1024),
                VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT,
                VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, true);
        scratchBuffer = sb.buffer();
        scratchMemory = sb.memory();
        scratchAddr = bufferAddress(scratchBuffer);

        Buf ib = createBuffer((long) MAX_INSTANCES * VkAccelerationStructureInstanceKHR.SIZEOF,
                VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT
                        | VK_BUFFER_USAGE_ACCELERATION_STRUCTURE_BUILD_INPUT_READ_ONLY_BIT_KHR,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, true);
        instBuffer = ib.buffer();
        instMemory = ib.memory();
        instMapped = map(instMemory, (long) MAX_INSTANCES * VkAccelerationStructureInstanceKHR.SIZEOF);

        Buf ub = createBuffer(608, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, false);
        uboBuffer = ub.buffer();
        uboMemory = ub.memory();
        uboMapped = map(uboMemory, 608);

        // Build all BLAS in one command buffer.
        oneTime(cmd -> {
            try (MemoryStack stack = stackPush()) {
                for (int d = 0; d < defCount; d++) {
                    Buf bb = createBuffer(sizes[d],
                            VK_BUFFER_USAGE_ACCELERATION_STRUCTURE_STORAGE_BIT_KHR
                                    | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT,
                            VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, true);
                    blasBuffer[d] = bb.buffer();
                    blasMemory[d] = bb.memory();
                    VkAccelerationStructureCreateInfoKHR ci =
                            VkAccelerationStructureCreateInfoKHR.calloc(stack)
                                    .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_CREATE_INFO_KHR)
                                    .buffer(bb.buffer())
                                    .size(sizes[d])
                                    .type(VK_ACCELERATION_STRUCTURE_TYPE_BOTTOM_LEVEL_KHR);
                    LongBuffer lb = stack.mallocLong(1);
                    check(vkCreateAccelerationStructureKHR(device, ci, null, lb), "create BLAS");
                    blas[d] = lb.get(0);
                    VkAccelerationStructureBuildGeometryInfoKHR info = blasBuildInfo(stack, d, blas[d]);
                    VkAccelerationStructureBuildRangeInfoKHR.Buffer range =
                            VkAccelerationStructureBuildRangeInfoKHR.calloc(1, stack);
                    range.get(0).primitiveCount(defTriCount[d]);
                    PointerBuffer ppRanges = stack.mallocPointer(1);
                    ppRanges.put(0, range.address());
                    VkAccelerationStructureBuildGeometryInfoKHR.Buffer infoBuf =
                            VkAccelerationStructureBuildGeometryInfoKHR.calloc(1, stack);
                    infoBuf.put(0, info);
                    vkCmdBuildAccelerationStructuresKHR(cmd, infoBuf, ppRanges);
                    VkAccelerationStructureDeviceAddressInfoKHR ai =
                            VkAccelerationStructureDeviceAddressInfoKHR.calloc(stack)
                                    .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_DEVICE_ADDRESS_INFO_KHR)
                                    .accelerationStructure(blas[d]);
                    blasAddr[d] = vkGetAccelerationStructureDeviceAddressKHR(device, ai);
                }
            }
        });
    }

    private VkAccelerationStructureBuildGeometryInfoKHR blasBuildInfo(
            MemoryStack stack, int def, long dstAs) {
        VkAccelerationStructureGeometryTrianglesDataKHR tris =
                VkAccelerationStructureGeometryTrianglesDataKHR.calloc(stack)
                        .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_GEOMETRY_TRIANGLES_DATA_KHR)
                        .vertexFormat(VK_FORMAT_R32G32B32_SFLOAT)
                        .vertexStride(12)
                        .maxVertex(defTriCount[def] * 3 - 1)
                        .indexType(VK_INDEX_TYPE_NONE_KHR);
        tris.vertexData().deviceAddress(vertAddr + (long) defVertOff[def] * 4);
        VkAccelerationStructureGeometryKHR geo = VkAccelerationStructureGeometryKHR.calloc(stack)
                .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_GEOMETRY_KHR)
                .geometryType(VK_GEOMETRY_TYPE_TRIANGLES_KHR)
                .flags(VK_GEOMETRY_OPAQUE_BIT_KHR);
        geo.geometry().triangles(tris);
        VkDeviceOrHostAddressKHR scratch = VkDeviceOrHostAddressKHR.calloc(stack)
                .deviceAddress(scratchAddr);
        VkAccelerationStructureGeometryKHR.Buffer geoBuf =
                VkAccelerationStructureGeometryKHR.calloc(1, stack);
        geoBuf.put(0, geo);
        VkAccelerationStructureBuildGeometryInfoKHR info =
                VkAccelerationStructureBuildGeometryInfoKHR.calloc(stack)
                        .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_BUILD_GEOMETRY_INFO_KHR)
                        .type(VK_ACCELERATION_STRUCTURE_TYPE_BOTTOM_LEVEL_KHR)
                        .flags(VK_BUILD_ACCELERATION_STRUCTURE_PREFER_FAST_TRACE_BIT_KHR)
                        .mode(VK_BUILD_ACCELERATION_STRUCTURE_MODE_BUILD_KHR)
                        .scratchData(scratch);
        info.pGeometries(geoBuf);
        if (dstAs != 0) info.dstAccelerationStructure(dstAs);
        return info;
    }

    private VkAccelerationStructureBuildGeometryInfoKHR tlasBuildInfo(
            MemoryStack stack, long instAddr, long dstAs) {
        VkAccelerationStructureGeometryInstancesDataKHR inst =
                VkAccelerationStructureGeometryInstancesDataKHR.calloc(stack)
                        .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_GEOMETRY_INSTANCES_DATA_KHR)
                        .arrayOfPointers(false);
        inst.data().deviceAddress(instAddr);
        VkAccelerationStructureGeometryKHR geo = VkAccelerationStructureGeometryKHR.calloc(stack)
                .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_GEOMETRY_KHR)
                .geometryType(VK_GEOMETRY_TYPE_INSTANCES_KHR)
                .flags(VK_GEOMETRY_OPAQUE_BIT_KHR);
        geo.geometry().instances(inst);
        VkDeviceOrHostAddressKHR scratch = VkDeviceOrHostAddressKHR.calloc(stack)
                .deviceAddress(scratchAddr);
        VkAccelerationStructureGeometryKHR.Buffer geoBuf =
                VkAccelerationStructureGeometryKHR.calloc(1, stack);
        geoBuf.put(0, geo);
        VkAccelerationStructureBuildGeometryInfoKHR info =
                VkAccelerationStructureBuildGeometryInfoKHR.calloc(stack)
                        .sType(VK_STRUCTURE_TYPE_ACCELERATION_STRUCTURE_BUILD_GEOMETRY_INFO_KHR)
                        .type(VK_ACCELERATION_STRUCTURE_TYPE_TOP_LEVEL_KHR)
                        .flags(VK_BUILD_ACCELERATION_STRUCTURE_PREFER_FAST_TRACE_BIT_KHR)
                        .mode(VK_BUILD_ACCELERATION_STRUCTURE_MODE_BUILD_KHR)
                        .scratchData(scratch);
        info.pGeometries(geoBuf);
        if (dstAs != 0) info.dstAccelerationStructure(dstAs);
        return info;
    }

    // ------------------------------------------------------------------
    // Pipeline: descriptors, shaders, RT pipeline, SBT
    // ------------------------------------------------------------------

    private long createShaderModule(byte[] spirv) {
        try (MemoryStack stack = stackPush()) {
            ByteBuffer code = memAlloc(spirv.length);
            code.put(spirv).flip();
            VkShaderModuleCreateInfo ci = VkShaderModuleCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO)
                    .pCode(code);
            LongBuffer lb = stack.mallocLong(1);
            check(vkCreateShaderModule(device, ci, null, lb), "vkCreateShaderModule");
            memFree(code);
            return lb.get(0);
        }
    }

    private static byte[] loadSpv(String name) {
        String path = "/assets/ultimate_transportation/rt/" + name;
        try (InputStream in = RtRuntime.class.getResourceAsStream(path)) {
            if (in == null) throw new RuntimeException("shader resource missing: " + path);
            return in.readAllBytes();
        } catch (java.io.IOException e) {
            throw new RuntimeException("shader read failed: " + path, e);
        }
    }

    private void buildPipeline() {
        try (MemoryStack stack = stackPush()) {
            // --- descriptor set layout ---
            VkDescriptorSetLayoutBinding.Buffer bindings =
                    VkDescriptorSetLayoutBinding.calloc(5, stack);
            bindings.get(0).binding(0).descriptorType(VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR)
                    .descriptorCount(1)
                    .stageFlags(VK_SHADER_STAGE_RAYGEN_BIT_KHR | VK_SHADER_STAGE_CLOSEST_HIT_BIT_KHR);
            bindings.get(1).binding(1).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE)
                    .descriptorCount(1).stageFlags(VK_SHADER_STAGE_RAYGEN_BIT_KHR);
            bindings.get(2).binding(2).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                    .descriptorCount(1).stageFlags(VK_SHADER_STAGE_CLOSEST_HIT_BIT_KHR);
            bindings.get(3).binding(3).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                    .descriptorCount(1).stageFlags(VK_SHADER_STAGE_CLOSEST_HIT_BIT_KHR);
            bindings.get(4).binding(4).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                    .descriptorCount(1)
                    .stageFlags(VK_SHADER_STAGE_RAYGEN_BIT_KHR | VK_SHADER_STAGE_CLOSEST_HIT_BIT_KHR);
            VkDescriptorSetLayoutCreateInfo lci = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                    .pBindings(bindings);
            LongBuffer lb = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(device, lci, null, lb), "vkCreateDescriptorSetLayout");
            descLayout = lb.get(0);

            VkDescriptorPoolSize.Buffer poolSizes = VkDescriptorPoolSize.calloc(4, stack);
            poolSizes.get(0).type(VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR).descriptorCount(1);
            poolSizes.get(1).type(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(1);
            poolSizes.get(2).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(2);
            poolSizes.get(3).type(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1);
            VkDescriptorPoolCreateInfo pci = VkDescriptorPoolCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO)
                    .maxSets(1)
                    .pPoolSizes(poolSizes);
            check(vkCreateDescriptorPool(device, pci, null, lb), "vkCreateDescriptorPool");
            descPool = lb.get(0);

            VkDescriptorSetAllocateInfo sai = VkDescriptorSetAllocateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO)
                    .descriptorPool(descPool)
                    .pSetLayouts(stack.longs(descLayout));
            check(vkAllocateDescriptorSets(device, sai, lb), "vkAllocateDescriptorSets");
            descSet = lb.get(0);

            // Static descriptor writes (image binding is rewritten on resize).
            VkWriteDescriptorSetAccelerationStructureKHR asWrite =
                    VkWriteDescriptorSetAccelerationStructureKHR.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET_ACCELERATION_STRUCTURE_KHR)
                            .pAccelerationStructures(stack.longs(tlas));
            VkDescriptorBufferInfo.Buffer vertInfo = VkDescriptorBufferInfo.calloc(1, stack);
            vertInfo.get(0).buffer(vertBuffer).range(VK_WHOLE_SIZE);
            VkDescriptorBufferInfo.Buffer attrInfo = VkDescriptorBufferInfo.calloc(1, stack);
            attrInfo.get(0).buffer(attrBuffer).range(VK_WHOLE_SIZE);
            VkDescriptorBufferInfo.Buffer uboInfo = VkDescriptorBufferInfo.calloc(1, stack);
            uboInfo.get(0).buffer(uboBuffer).range(VK_WHOLE_SIZE);
            VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(4, stack);
            writes.get(0).sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    .dstSet(descSet).dstBinding(0)
                    .descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR)
                    .pNext(asWrite.address());
            writes.get(1).sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    .dstSet(descSet).dstBinding(2)
                    .descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                    .pBufferInfo(vertInfo);
            writes.get(2).sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    .dstSet(descSet).dstBinding(3)
                    .descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                    .pBufferInfo(attrInfo);
            writes.get(3).sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    .dstSet(descSet).dstBinding(4)
                    .descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                    .pBufferInfo(uboInfo);
            vkUpdateDescriptorSets(device, writes, null);

            // --- pipeline layout ---
            VkPipelineLayoutCreateInfo plci = VkPipelineLayoutCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO)
                    .pSetLayouts(stack.longs(descLayout));
            check(vkCreatePipelineLayout(device, plci, null, lb), "vkCreatePipelineLayout");
            pipelineLayout = lb.get(0);

            // --- shader stages + groups ---
            long rgen = createShaderModule(loadSpv("rt.rgen.spv"));
            long rmiss = createShaderModule(loadSpv("rt.rmiss.spv"));
            long smiss = createShaderModule(loadSpv("rt_shadow.rmiss.spv"));
            long rchit = createShaderModule(loadSpv("rt.rchit.spv"));
            VkPipelineShaderStageCreateInfo.Buffer stages =
                    VkPipelineShaderStageCreateInfo.calloc(4, stack);
            long[] mods = {rgen, rmiss, smiss, rchit};
            int[] stageBits = {VK_SHADER_STAGE_RAYGEN_BIT_KHR, VK_SHADER_STAGE_MISS_BIT_KHR,
                    VK_SHADER_STAGE_MISS_BIT_KHR, VK_SHADER_STAGE_CLOSEST_HIT_BIT_KHR};
            for (int i = 0; i < 4; i++) {
                stages.get(i).sType(VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                        .stage(stageBits[i]).module(mods[i]).pName(stack.UTF8("main"));
            }
            VkRayTracingShaderGroupCreateInfoKHR.Buffer groups =
                    VkRayTracingShaderGroupCreateInfoKHR.calloc(4, stack);
            groups.get(0).sType(VK_STRUCTURE_TYPE_RAY_TRACING_SHADER_GROUP_CREATE_INFO_KHR)
                    .type(VK_RAY_TRACING_SHADER_GROUP_TYPE_GENERAL_KHR)
                    .generalShader(0)
                    .closestHitShader(VK_SHADER_UNUSED_KHR)
                    .anyHitShader(VK_SHADER_UNUSED_KHR)
                    .intersectionShader(VK_SHADER_UNUSED_KHR);
            groups.get(1).sType(VK_STRUCTURE_TYPE_RAY_TRACING_SHADER_GROUP_CREATE_INFO_KHR)
                    .type(VK_RAY_TRACING_SHADER_GROUP_TYPE_GENERAL_KHR)
                    .generalShader(1)
                    .closestHitShader(VK_SHADER_UNUSED_KHR)
                    .anyHitShader(VK_SHADER_UNUSED_KHR)
                    .intersectionShader(VK_SHADER_UNUSED_KHR);
            groups.get(2).sType(VK_STRUCTURE_TYPE_RAY_TRACING_SHADER_GROUP_CREATE_INFO_KHR)
                    .type(VK_RAY_TRACING_SHADER_GROUP_TYPE_GENERAL_KHR)
                    .generalShader(2)
                    .closestHitShader(VK_SHADER_UNUSED_KHR)
                    .anyHitShader(VK_SHADER_UNUSED_KHR)
                    .intersectionShader(VK_SHADER_UNUSED_KHR);
            groups.get(3).sType(VK_STRUCTURE_TYPE_RAY_TRACING_SHADER_GROUP_CREATE_INFO_KHR)
                    .type(VK_RAY_TRACING_SHADER_GROUP_TYPE_TRIANGLES_HIT_GROUP_KHR)
                    .generalShader(VK_SHADER_UNUSED_KHR)
                    .closestHitShader(3)
                    .anyHitShader(VK_SHADER_UNUSED_KHR)
                    .intersectionShader(VK_SHADER_UNUSED_KHR);
            VkRayTracingPipelineCreateInfoKHR pci2 = VkRayTracingPipelineCreateInfoKHR.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_RAY_TRACING_PIPELINE_CREATE_INFO_KHR)
                    .pStages(stages)
                    .pGroups(groups)
                    .maxPipelineRayRecursionDepth(2)
                    .layout(pipelineLayout);
            LongBuffer pipeBuf = stack.mallocLong(1);
            VkRayTracingPipelineCreateInfoKHR.Buffer pciBuf =
                    VkRayTracingPipelineCreateInfoKHR.calloc(1, stack);
            pciBuf.put(0, pci2);
            check(vkCreateRayTracingPipelinesKHR(device, VK_NULL_HANDLE, VK_NULL_HANDLE,
                    pciBuf, null, pipeBuf), "vkCreateRayTracingPipelinesKHR");
            pipeline = pipeBuf.get(0);
            for (long m : mods) vkDestroyShaderModule(device, m, null);

            // --- shader binding table ---
            VkPhysicalDeviceRayTracingPipelinePropertiesKHR rtProps =
                    VkPhysicalDeviceRayTracingPipelinePropertiesKHR.calloc(stack)
                            .sType(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_RAY_TRACING_PIPELINE_PROPERTIES_KHR);
            VkPhysicalDeviceProperties2 props2 = VkPhysicalDeviceProperties2.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2);
            props2.pNext(rtProps.address());
            vkGetPhysicalDeviceProperties2(physical, props2);
            int handleSize = rtProps.shaderGroupHandleSize();
            int handleAlign = rtProps.shaderGroupHandleAlignment();
            int baseAlign = rtProps.shaderGroupBaseAlignment();
            ByteBuffer handles = memAlloc(handleSize * 4);
            check(vkGetRayTracingShaderGroupHandlesKHR(device, pipeline, 0, 4, handles),
                    "vkGetRayTracingShaderGroupHandlesKHR");
            int recordSize = align(handleSize, handleAlign);
            int stride = align(recordSize, baseAlign);
            Buf sbt = createBuffer((long) stride * 4,
                    VK_BUFFER_USAGE_SHADER_BINDING_TABLE_BIT_KHR
                            | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT,
                    VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, true);
            sbtBuffer = sbt.buffer();
            sbtMemory = sbt.memory();
            ByteBuffer sbtDst = map(sbtMemory, (long) stride * 4);
            for (int g = 0; g < 4; g++) {
                ByteBuffer src = handles.slice(g * handleSize, handleSize);
                ByteBuffer dstSlice = sbtDst.slice(g * stride, handleSize);
                dstSlice.put(src);
            }
            vkUnmapMemory(device, sbtMemory);
            memFree(handles);
            long sbtAddr = bufferAddress(sbtBuffer);
            sbtRegions = VkStridedDeviceAddressRegionKHR.calloc(4);
            sbtRegions.get(0).deviceAddress(sbtAddr).stride(stride).size(stride);
            sbtRegions.get(1).deviceAddress(sbtAddr + stride).stride(stride).size(2L * stride);
            sbtRegions.get(2).deviceAddress(sbtAddr + 3L * stride).stride(stride).size(stride);
            sbtRegions.get(3).deviceAddress(0).stride(0).size(0);
        }
    }

    private static int align(int v, int a) {
        return (v + a - 1) & ~(a - 1);
    }

    // ------------------------------------------------------------------
    // Output image
    // ------------------------------------------------------------------

    private void ensureSize(int w, int h) {
        if (image != 0 && w == imgW && h == imgH) return;
        if (image != 0) {
            vkDestroyImageView(device, imageView, null);
            vkDestroyImage(device, image, null);
            vkFreeMemory(device, imageMemory, null);
            vkDestroyBuffer(device, readBuffer, null);
            vkFreeMemory(device, readMemory, null);
            image = 0;
        }
        try (MemoryStack stack = stackPush()) {
            VkImageCreateInfo ci = VkImageCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO)
                    .imageType(VK_IMAGE_TYPE_2D)
                    .format(VK_FORMAT_R8G8B8A8_UNORM)
                    .usage(VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT)
                    .tiling(VK_IMAGE_TILING_OPTIMAL)
                    .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED)
                    .samples(VK_SAMPLE_COUNT_1_BIT)
                    .sharingMode(VK_SHARING_MODE_EXCLUSIVE);
            ci.extent().width(w).height(h).depth(1);
            ci.mipLevels(1).arrayLayers(1);
            LongBuffer lb = stack.mallocLong(1);
            check(vkCreateImage(device, ci, null, lb), "vkCreateImage");
            image = lb.get(0);
            VkMemoryRequirements req = VkMemoryRequirements.calloc(stack);
            vkGetImageMemoryRequirements(device, image, req);
            VkMemoryAllocateInfo ai = VkMemoryAllocateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
                    .allocationSize(req.size())
                    .memoryTypeIndex(findMemoryType(req.memoryTypeBits(),
                            VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT));
            check(vkAllocateMemory(device, ai, null, lb), "vkAllocateMemory(image)");
            imageMemory = lb.get(0);
            vkBindImageMemory(device, image, imageMemory, 0);
            VkImageViewCreateInfo vci = VkImageViewCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO)
                    .image(image)
                    .viewType(VK_IMAGE_VIEW_TYPE_2D)
                    .format(VK_FORMAT_R8G8B8A8_UNORM);
            vci.subresourceRange()
                    .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                    .levelCount(1)
                    .layerCount(1);
            check(vkCreateImageView(device, vci, null, lb), "vkCreateImageView");
            imageView = lb.get(0);
            imgW = w;
            imgH = h;
        }
        Buf rb = createBuffer((long) w * h * 4, VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, false);
        readBuffer = rb.buffer();
        readMemory = rb.memory();
        // transition to GENERAL + update the storage-image descriptor
        oneTime(cmd -> {
            try (MemoryStack stack = stackPush()) {
                VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack);
                barrier.get(0).sType(VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER)
                        .oldLayout(VK_IMAGE_LAYOUT_UNDEFINED)
                        .newLayout(VK_IMAGE_LAYOUT_GENERAL)
                        .srcAccessMask(0)
                        .dstAccessMask(VK_ACCESS_SHADER_WRITE_BIT)
                        .image(image);
                barrier.get(0).subresourceRange()
                        .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                        .levelCount(1)
                        .layerCount(1);
                vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                        VK_PIPELINE_STAGE_RAY_TRACING_SHADER_BIT_KHR, 0,
                        null, null, barrier);
                VkDescriptorImageInfo.Buffer imgInfo = VkDescriptorImageInfo.calloc(1, stack);
                imgInfo.get(0).imageView(imageView).imageLayout(VK_IMAGE_LAYOUT_GENERAL);
                VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(1, stack);
                writes.get(0).sType(VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                        .dstSet(descSet).dstBinding(1)
                        .descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE)
                        .pImageInfo(imgInfo);
                vkUpdateDescriptorSets(device, writes, null);
            }
        });
    }

    // ------------------------------------------------------------------
    // Frame rendering
    // ------------------------------------------------------------------

    @Override
    public synchronized int[] renderFrame(String[] ids, float[] flat, float[] camPos,
                                          float[] camQuat, float fovDeg, int width, int height,
                                          boolean withGround) {
        if (failed) return null;
        if (!initialized) {
            init();
            if (!initialized) return null;
        }
        try {
            return renderInternal(ids, flat, camPos, camQuat, fovDeg, width, height, withGround);
        } catch (Throwable t) {
            System.err.println("[UT-RT] frame failed, RT disabled: " + t);
            t.printStackTrace();
            failed = true;
            return null;
        }
    }

    private int defIndexOf(String id) {
        for (int i = 0; i < defCount; i++) {
            if (defIds[i].equals(id)) return i;
        }
        // tolerate ids stored without the ut: prefix and vice versa
        String alt = id.startsWith("ut:") ? id.substring(3) : "ut:" + id;
        for (int i = 0; i < defCount; i++) {
            if (defIds[i].equals(alt)) return i;
        }
        return -1;
    }

    private int[] renderInternal(String[] ids, float[] flat, float[] camPos, float[] camQuat,
                                 float fovDeg, int width, int height, boolean withGround) {
        ensureSize(width, height);
        int n = Math.min(ids.length, MAX_INSTANCES - 1);
        int total = n + (withGround ? 1 : 0);
        float minY = Float.MAX_VALUE;
        for (int i = 0; i < n; i++) minY = Math.min(minY, flat[i * 5 + 1]);

        // instances
        VkAccelerationStructureInstanceKHR.Buffer insts =
                new VkAccelerationStructureInstanceKHR.Buffer(instMapped);
        for (int i = 0; i < n; i++) {
            int def = defIndexOf(ids[i]);
            if (def < 0) def = 0;
            float x = flat[i * 5], y = flat[i * 5 + 1], z = flat[i * 5 + 2];
            // The rasterizer's model matrix is R_y(-yaw) * R_x(-pitch);
            // replicate exactly so both paths place vehicles identically.
            double yaw = -Math.toRadians(flat[i * 5 + 3]);
            double pitch = -Math.toRadians(flat[i * 5 + 4]);
            double cY = Math.cos(yaw), sY = Math.sin(yaw);
            double cP = Math.cos(pitch), sP = Math.sin(pitch);
            VkAccelerationStructureInstanceKHR inst = insts.get(i);
            FloatBuffer m = inst.transform().matrix();
            m.put(0, (float) cY);
            m.put(1, (float) (sY * sP));
            m.put(2, (float) (sY * cP));
            m.put(3, x);
            m.put(4, 0f);
            m.put(5, (float) cP);
            m.put(6, (float) -sP);
            m.put(7, y);
            m.put(8, (float) -sY);
            m.put(9, (float) (cY * sP));
            m.put(10, (float) (cY * cP));
            m.put(11, z);
            inst.instanceCustomIndex(def);
            inst.mask(0xFF);
            inst.instanceShaderBindingTableRecordOffset(0);
            inst.flags(VK_GEOMETRY_INSTANCE_TRIANGLE_FACING_CULL_DISABLE_BIT_KHR);
            inst.accelerationStructureReference(blasAddr[def]);
        }
        if (withGround) {
            VkAccelerationStructureInstanceKHR inst = insts.get(n);
            FloatBuffer m = inst.transform().matrix();
            for (int k = 0; k < 12; k++) m.put(k, 0f);
            m.put(0, 1f);
            m.put(5, 1f);
            m.put(10, 1f);
            m.put(7, minY == Float.MAX_VALUE ? 0f : minY - 0.02f);
            inst.instanceCustomIndex(GROUND_DEF);
            inst.mask(0xFF);
            inst.instanceShaderBindingTableRecordOffset(0);
            inst.flags(VK_GEOMETRY_INSTANCE_TRIANGLE_FACING_CULL_DISABLE_BIT_KHR);
            inst.accelerationStructureReference(blasAddr[GROUND_DEF]);
        }

        // UBO
        float[] right = quatRotate(camQuat, 1, 0, 0);
        float[] up = quatRotate(camQuat, 0, 1, 0);
        float[] fwd = quatRotate(camQuat, 0, 0, -1);
        FloatBuffer ubo = uboMapped.asFloatBuffer();
        ubo.put(0, camPos[0]);
        ubo.put(1, camPos[1]);
        ubo.put(2, camPos[2]);
        ubo.put(3, 0f);
        ubo.put(4, right[0]);
        ubo.put(5, right[1]);
        ubo.put(6, right[2]);
        ubo.put(7, 0f);
        ubo.put(8, up[0]);
        ubo.put(9, up[1]);
        ubo.put(10, up[2]);
        ubo.put(11, 0f);
        ubo.put(12, fwd[0]);
        ubo.put(13, fwd[1]);
        ubo.put(14, fwd[2]);
        ubo.put(15, 0f);
        float[] sun = RtBridge.SUN;
        ubo.put(16, sun[0]);
        ubo.put(17, sun[1]);
        ubo.put(18, sun[2]);
        ubo.put(19, 0f);
        ubo.put(20, (float) Math.tan(Math.toRadians(fovDeg) / 2.0));
        ubo.put(21, (float) width / (float) height);
        ubo.put(22, 0f);
        ubo.put(23, 0f);
        IntBuffer uboI = uboMapped.asIntBuffer();
        for (int d = 0; d < MAX_DEFS; d++) {
            uboI.put(24 + d * 4, defTriOff[d]);
            uboI.put(24 + MAX_DEFS * 4 + d * 4, defVertOff[d]);
        }

        long instAddr = bufferAddress(instBuffer);
        oneTime(cmd -> {
            try (MemoryStack stack = stackPush()) {
                // host writes -> build
                VkMemoryBarrier.Buffer mb = VkMemoryBarrier.calloc(1, stack);
                mb.get(0).sType(VK_STRUCTURE_TYPE_MEMORY_BARRIER)
                        .srcAccessMask(VK_ACCESS_HOST_WRITE_BIT)
                        .dstAccessMask(VK_ACCESS_ACCELERATION_STRUCTURE_READ_BIT_KHR
                                | VK_ACCESS_ACCELERATION_STRUCTURE_WRITE_BIT_KHR
                                | VK_ACCESS_SHADER_READ_BIT);
                vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_HOST_BIT,
                        VK_PIPELINE_STAGE_ACCELERATION_STRUCTURE_BUILD_BIT_KHR
                                | VK_PIPELINE_STAGE_RAY_TRACING_SHADER_BIT_KHR,
                        0, mb, null, null);
                // TLAS rebuild
                VkAccelerationStructureBuildGeometryInfoKHR info =
                        tlasBuildInfo(stack, instAddr, tlas);
                VkAccelerationStructureBuildRangeInfoKHR.Buffer range =
                        VkAccelerationStructureBuildRangeInfoKHR.calloc(1, stack);
                range.get(0).primitiveCount(total);
                PointerBuffer ppRanges = stack.mallocPointer(1);
                ppRanges.put(0, range.address());
                VkAccelerationStructureBuildGeometryInfoKHR.Buffer infoBuf =
                        VkAccelerationStructureBuildGeometryInfoKHR.calloc(1, stack);
                infoBuf.put(0, info);
                vkCmdBuildAccelerationStructuresKHR(cmd, infoBuf, ppRanges);
                // build -> trace
                VkMemoryBarrier.Buffer mb2 = VkMemoryBarrier.calloc(1, stack);
                mb2.get(0).sType(VK_STRUCTURE_TYPE_MEMORY_BARRIER)
                        .srcAccessMask(VK_ACCESS_ACCELERATION_STRUCTURE_WRITE_BIT_KHR)
                        .dstAccessMask(VK_ACCESS_ACCELERATION_STRUCTURE_READ_BIT_KHR);
                vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ACCELERATION_STRUCTURE_BUILD_BIT_KHR,
                        VK_PIPELINE_STAGE_RAY_TRACING_SHADER_BIT_KHR, 0, mb2, null, null);
                // trace
                vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_RAY_TRACING_KHR, pipeline);
                vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_RAY_TRACING_KHR,
                        pipelineLayout, 0, stack.longs(descSet), null);
                vkCmdTraceRaysKHR(cmd, sbtRegions.get(0), sbtRegions.get(1),
                        sbtRegions.get(2), sbtRegions.get(3), width, height, 1);
                // image -> transfer src, copy to readback
                VkImageMemoryBarrier.Buffer ib = VkImageMemoryBarrier.calloc(1, stack);
                ib.get(0).sType(VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER)
                        .oldLayout(VK_IMAGE_LAYOUT_GENERAL)
                        .newLayout(VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL)
                        .srcAccessMask(VK_ACCESS_SHADER_WRITE_BIT)
                        .dstAccessMask(VK_ACCESS_TRANSFER_READ_BIT)
                        .image(image);
                ib.get(0).subresourceRange()
                        .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                        .levelCount(1)
                        .layerCount(1);
                vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_RAY_TRACING_SHADER_BIT_KHR,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, 0, null, null, ib);
                VkBufferImageCopy.Buffer copy = VkBufferImageCopy.calloc(1, stack);
                copy.get(0).imageSubresource()
                        .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                        .layerCount(1);
                copy.get(0).imageExtent().width(width).height(height).depth(1);
                vkCmdCopyImageToBuffer(cmd, image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        readBuffer, copy);
                VkImageMemoryBarrier.Buffer ib2 = VkImageMemoryBarrier.calloc(1, stack);
                ib2.get(0).sType(VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER)
                        .oldLayout(VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL)
                        .newLayout(VK_IMAGE_LAYOUT_GENERAL)
                        .srcAccessMask(VK_ACCESS_TRANSFER_READ_BIT)
                        .dstAccessMask(VK_ACCESS_SHADER_WRITE_BIT)
                        .image(image);
                ib2.get(0).subresourceRange()
                        .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                        .levelCount(1)
                        .layerCount(1);
                vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT,
                        VK_PIPELINE_STAGE_RAY_TRACING_SHADER_BIT_KHR, 0, null, null, ib2);
            }
        });

        ByteBuffer px = map(readMemory, (long) width * height * 4);
        int[] out = new int[width * height];
        for (int i = 0; i < out.length; i++) {
            int r = px.get(i * 4) & 0xFF;
            int g = px.get(i * 4 + 1) & 0xFF;
            int b = px.get(i * 4 + 2) & 0xFF;
            int a = px.get(i * 4 + 3) & 0xFF;
            out[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        vkUnmapMemory(device, readMemory);
        return out;
    }

    private static float[] quatRotate(float[] q, float x, float y, float z) {
        float qx = q[0], qy = q[1], qz = q[2], qw = q[3];
        // v' = v + 2 * cross(q.xyz, cross(q.xyz, v) + qw * v)
        float cx = qy * z - qz * y + qw * x;
        float cy = qz * x - qx * z + qw * y;
        float cz = qx * y - qy * x + qw * z;
        return new float[]{
                x + 2 * (qy * cz - qz * cy),
                y + 2 * (qz * cx - qx * cz),
                z + 2 * (qx * cy - qy * cx)};
    }

    // ------------------------------------------------------------------
    // Shutdown
    // ------------------------------------------------------------------

    @Override
    public synchronized void shutdown() {
        if (device != null) {
            try {
                vkDeviceWaitIdle(device);
            } catch (Throwable ignored) {
            }
            if (instMapped != null) vkUnmapMemory(device, instMemory);
            if (uboMapped != null) vkUnmapMemory(device, uboMemory);
            instMapped = null;
            uboMapped = null;
            if (image != 0) {
                vkDestroyImageView(device, imageView, null);
                vkDestroyImage(device, image, null);
                vkFreeMemory(device, imageMemory, null);
                vkDestroyBuffer(device, readBuffer, null);
                vkFreeMemory(device, readMemory, null);
                image = 0;
            }
            if (pipeline != 0) vkDestroyPipeline(device, pipeline, null);
            if (pipelineLayout != 0) vkDestroyPipelineLayout(device, pipelineLayout, null);
            if (descPool != 0) vkDestroyDescriptorPool(device, descPool, null);
            if (descLayout != 0) vkDestroyDescriptorSetLayout(device, descLayout, null);
            if (sbtBuffer != 0) {
                vkDestroyBuffer(device, sbtBuffer, null);
                vkFreeMemory(device, sbtMemory, null);
            }
            if (sbtRegions != null) {
                sbtRegions.free();
                sbtRegions = null;
            }
            if (tlas != 0) vkDestroyAccelerationStructureKHR(device, tlas, null);
            if (tlasBuffer != 0) {
                vkDestroyBuffer(device, tlasBuffer, null);
                vkFreeMemory(device, tlasMemory, null);
            }
            for (int d = 0; d < blas.length; d++) {
                if (blas[d] != 0) vkDestroyAccelerationStructureKHR(device, blas[d], null);
                if (blasBuffer[d] != 0) {
                    vkDestroyBuffer(device, blasBuffer[d], null);
                    vkFreeMemory(device, blasMemory[d], null);
                }
            }
            if (scratchBuffer != 0) {
                vkDestroyBuffer(device, scratchBuffer, null);
                vkFreeMemory(device, scratchMemory, null);
            }
            if (instBuffer != 0) {
                vkDestroyBuffer(device, instBuffer, null);
                vkFreeMemory(device, instMemory, null);
            }
            if (uboBuffer != 0) {
                vkDestroyBuffer(device, uboBuffer, null);
                vkFreeMemory(device, uboMemory, null);
            }
            if (vertBuffer != 0) {
                vkDestroyBuffer(device, vertBuffer, null);
                vkFreeMemory(device, vertMemory, null);
            }
            if (attrBuffer != 0) {
                vkDestroyBuffer(device, attrBuffer, null);
                vkFreeMemory(device, attrMemory, null);
            }
            if (fence != 0) vkDestroyFence(device, fence, null);
            if (cmdPool != 0) vkDestroyCommandPool(device, cmdPool, null);
            vkDestroyDevice(device, null);
            device = null;
        }
        if (instance != null) {
            vkDestroyInstance(instance, null);
            instance = null;
        }
        if (memProps != null) {
            memProps.free();
            memProps = null;
        }
        initialized = false;
    }
}
