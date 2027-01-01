package ee.lastpagans.recruitsrtscamera.crowd.client.mesh;

import ee.lastpagans.recruitsrtscamera.crowd.client.gpu.GpuMesh;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.MeshKey;
import net.minecraft.resources.ResourceLocation;

public record MeshHandle(MeshKey key, GpuMesh mesh, ResourceLocation texture, int tint,
                         boolean cull) {}
