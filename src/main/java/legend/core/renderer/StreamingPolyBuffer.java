package legend.core.renderer;

import legend.game.tmd.TmdObjLoader;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.function.Supplier;

import static legend.core.GameEngine.RENDERER;
import static legend.game.tmd.TmdObjLoader.CLUT_SIZE;
import static legend.game.tmd.TmdObjLoader.COLOUR_SIZE;
import static legend.game.tmd.TmdObjLoader.FLAGS_SIZE;
import static legend.game.tmd.TmdObjLoader.NORM_SIZE;
import static legend.game.tmd.TmdObjLoader.POS_SIZE;
import static legend.game.tmd.TmdObjLoader.TPAGE_SIZE;
import static legend.game.tmd.TmdObjLoader.UV_SIZE;

/**
 * Reusable streaming untextured {@link MeshObj} buffer for per-frame combat effects.
 * Avoids allocating and deleting a new VAO/VBO every frame while keeping normalized
 * analytic coordinates in {@code inUv} without setting {@link TmdObjLoader#TEXTURED_FLAG}.
 */
public final class StreamingPolyBuffer {
  private static final int VERTEX_SIZE = POS_SIZE + NORM_SIZE + UV_SIZE + TPAGE_SIZE + CLUT_SIZE + COLOUR_SIZE + FLAGS_SIZE;

  private final String name;
  private final VertexOrder vertexOrder;
  @Nullable
  private final Translucency translucency;
  private final float flags;
  private final Supplier<RenderApi> apiSupplier;

  @Nullable
  private MeshObj obj;
  @Nullable
  private Mesh mesh;
  private float[] vertices = new float[0];
  private int capacityVertices;
  private int vertexCount;

  private boolean subframeBlendEnabled;
  private float[] prevVertices = new float[0];
  private float[] currVertices = new float[0];
  private int prevVertexCount;
  private int currVertexCount;
  private long lastUploadTick = Long.MIN_VALUE;
  private boolean blendReady;
  private static final float SUBFRAME_JUMP_LIMIT = 120.0f;

  public StreamingPolyBuffer(final String name, final VertexOrder vertexOrder, @Nullable final Translucency translucency) {
    this(name, vertexOrder, translucency, RENDERER::api);
  }

  public StreamingPolyBuffer(final String name, final VertexOrder vertexOrder, @Nullable final Translucency translucency, final Supplier<RenderApi> apiSupplier) {
    this.name = name;
    this.vertexOrder = vertexOrder;
    this.translucency = translucency;
    this.apiSupplier = apiSupplier;
    this.flags = TmdObjLoader.COLOURED_FLAG | (translucency != null ? TmdObjLoader.TRANSLUCENT_FLAG : 0);
  }

  /** Enables two-tick screen-space {@code (x, y)} subframe blending via {@link #blendSubframe(float)}. */
  public void enableSubframeBlend() {
    this.subframeBlendEnabled = true;
  }

  /**
   * Blends vertex screen-space {@code (x, y)} coordinates between the previous and current tick snapshots.
   * Restores exact {@code currVertices} when {@code ratio >= 1.0f}, snapshots are unavailable/mismatched,
   * or any vertex jumps beyond {@link #SUBFRAME_JUMP_LIMIT}.
   */
  public void blendSubframe(final float ratio) {
    this.blendSubframe(ratio, false);
  }

  /**
   * Blends vertex screen-space {@code (x, y)} coordinates between the previous and current tick snapshots,
   * snapping cleanly if {@code cameraCut} is true (checked at blend time after {@code FrameInterpolator.capture}).
   */
  public void blendSubframe(final float ratio, final boolean cameraCut) {
    if(!this.subframeBlendEnabled || this.mesh == null || this.currVertexCount == 0) {
      return;
    }
    final int floatCount = this.currVertexCount * VERTEX_SIZE;
    final float[] target = this.mesh.vertices();
    if(target.length < floatCount) {
      return;
    }

    boolean snap = cameraCut || !this.blendReady || this.prevVertexCount != this.currVertexCount || ratio >= 1.0f;
    if(!snap) {
      for(int i = 0; i < floatCount; i += VERTEX_SIZE) {
        if(Math.abs(this.currVertices[i] - this.prevVertices[i]) > SUBFRAME_JUMP_LIMIT
          || Math.abs(this.currVertices[i + 1] - this.prevVertices[i + 1]) > SUBFRAME_JUMP_LIMIT) {
          snap = true;
          break;
        }
      }
    }

    if(snap) {
      System.arraycopy(this.currVertices, 0, target, 0, floatCount);
    } else {
      final float t = Math.max(0.0f, ratio);
      System.arraycopy(this.currVertices, 0, target, 0, floatCount);
      for(int i = 0; i < floatCount; i += VERTEX_SIZE) {
        target[i] = this.prevVertices[i] + (this.currVertices[i] - this.prevVertices[i]) * t;
        target[i + 1] = this.prevVertices[i + 1] + (this.currVertices[i + 1] - this.prevVertices[i + 1]) * t;
      }
    }
    this.mesh.update();
  }

  public void begin() {
    this.vertexCount = 0;
  }

  public int vertexCount() {
    return this.vertexCount;
  }

  public boolean isEmpty() {
    return this.vertexCount == 0;
  }

  public void vertex(final float x, final float y, final float z, final float u, final float v, final float r, final float g, final float b) {
    this.ensureCapacity(this.vertexCount + 1);
    int i = this.vertexCount * VERTEX_SIZE;
    this.vertices[i++] = x;
    this.vertices[i++] = y;
    this.vertices[i++] = z;
    this.vertices[i++] = 0.0f;
    this.vertices[i++] = 0.0f;
    this.vertices[i++] = 0.0f;
    this.vertices[i++] = 0.0f;
    this.vertices[i++] = u;
    this.vertices[i++] = v;
    this.vertices[i++] = 0.0f;
    this.vertices[i++] = 0.0f;
    this.vertices[i++] = r;
    this.vertices[i++] = g;
    this.vertices[i++] = b;
    this.vertices[i++] = 0.0f;
    this.vertices[i] = this.flags;
    this.vertexCount++;
  }

  public void vertex(final float x, final float y, final float z, final float r, final float g, final float b) {
    this.vertex(x, y, z, 0.5f, 0.5f, r, g, b);
  }

  /** Appends an exact native 2-triangle line quad matching {@code RenderEngine.queueLine} (width 1, no end extension). */
  public void lineSegment(
    final float x0, final float y0, final float z0, final float r0, final float g0, final float b0,
    final float x1, final float y1, final float z1, final float r1, final float g1, final float b1
  ) {
    final float dx = x0 - x1;
    final float dy = y0 - y1;
    final float len = (float)Math.sqrt(dx * dx + dy * dy);
    if(len <= 1e-4f) {
      return;
    }
    final float invLen = 1.0f / len;
    final float px = -dy * invLen;
    final float py = dx * invLen;

    // Triangle 1: (0,0), (1,0), (0,1)
    this.vertex(x0, y0, z0, 0.0f, 0.0f, r0, g0, b0);
    this.vertex(x0 + px, y0 + py, z0, 1.0f, 0.0f, r0, g0, b0);
    this.vertex(x1, y1, z1, 0.0f, 1.0f, r1, g1, b1);
    // Triangle 2: (1,0), (1,1), (0,1)
    this.vertex(x0 + px, y0 + py, z0, 1.0f, 0.0f, r0, g0, b0);
    this.vertex(x1 + px, y1 + py, z1, 1.0f, 1.0f, r1, g1, b1);
    this.vertex(x1, y1, z1, 0.0f, 1.0f, r1, g1, b1);
  }

  /** Appends a 2-triangle screen-space capsule quad between {@code (x0,y0)} and {@code (x1,y1)} with half-width {@code halfWidth}. */
  public void capsuleSegment(
    final float x0, final float y0, final float z0, final float r0, final float g0, final float b0,
    final float x1, final float y1, final float z1, final float r1, final float g1, final float b1,
    final float halfWidth
  ) {
    final float dx = x1 - x0;
    final float dy = y1 - y0;
    final float len = (float)Math.sqrt(dx * dx + dy * dy);
    if(len <= 1e-4f) {
      return;
    }
    final float invLen = 1.0f / len;
    final float nx = -dy * invLen * halfWidth;
    final float ny = dx * invLen * halfWidth;
    final float ex = dx * invLen * halfWidth * 0.5f;
    final float ey = dy * invLen * halfWidth * 0.5f;

    final float ax = x0 - ex;
    final float ay = y0 - ey;
    final float bx = x1 + ex;
    final float by = y1 + ey;

    // Triangle 1: A-left, A-right, B-left
    this.vertex(ax + nx, ay + ny, z0, 0.0f, 0.0f, r0, g0, b0);
    this.vertex(ax - nx, ay - ny, z0, 1.0f, 0.0f, r0, g0, b0);
    this.vertex(bx + nx, by + ny, z1, 0.0f, 1.0f, r1, g1, b1);
    // Triangle 2: A-right, B-right, B-left
    this.vertex(ax - nx, ay - ny, z0, 1.0f, 0.0f, r0, g0, b0);
    this.vertex(bx - nx, by - ny, z1, 1.0f, 1.0f, r1, g1, b1);
    this.vertex(bx + nx, by + ny, z1, 0.0f, 1.0f, r1, g1, b1);
  }

  private void ensureCapacity(final int neededVertices) {
    if(neededVertices <= this.capacityVertices) {
      return;
    }
    final int newCapacity = Math.max(neededVertices, Math.max(64, this.capacityVertices * 2));
    this.vertices = Arrays.copyOf(this.vertices, newCapacity * VERTEX_SIZE);
    this.capacityVertices = newCapacity;
    if(this.obj != null) {
      this.obj.delete();
      this.obj = null;
      this.mesh = null;
    }
    this.blendReady = false;
  }

  /** Clears subframe blending history (e.g. when an effect emits no vertices on a tick). */
  public void resetSubframeBlend() {
    this.prevVertexCount = 0;
    this.currVertexCount = 0;
    this.lastUploadTick = Long.MIN_VALUE;
    this.blendReady = false;
  }

  /** Uploads current vertex data to the GPU buffer, reusing the existing VAO/VBO when capacity suffices. */
  @Nullable
  public MeshObj upload() {
    return this.upload(Long.MIN_VALUE, false);
  }

  /**
   * Uploads current vertex data with explicit tick continuity and camera-cut tracking so skipped ticks
   * or camera cuts snap cleanly instead of blending across stale endpoints.
   */
  @Nullable
  public MeshObj upload(final long tick, final boolean cameraCut) {
    if(this.vertexCount == 0) {
      return null;
    }
    if(this.subframeBlendEnabled) {
      final int floatCount = this.vertexCount * VERTEX_SIZE;
      final boolean continuousTick = tick == Long.MIN_VALUE || (this.lastUploadTick != Long.MIN_VALUE && tick == this.lastUploadTick + 1);
      final float[] swap = this.prevVertices;
      this.prevVertices = this.currVertices;
      this.prevVertexCount = this.currVertexCount;
      this.currVertices = swap.length >= floatCount ? swap : new float[this.capacityVertices * VERTEX_SIZE];
      System.arraycopy(this.vertices, 0, this.currVertices, 0, floatCount);
      this.currVertexCount = this.vertexCount;
      this.blendReady = !cameraCut && continuousTick && this.prevVertexCount == this.currVertexCount && this.prevVertexCount > 0;
      this.lastUploadTick = tick;
    }
    if(this.obj == null || this.mesh == null) {
      final Mesh m = this.apiSupplier.get().makeMesh(
        this.name, this.vertexOrder, this.vertices, this.capacityVertices,
        false, this.translucency != null, this.translucency, BufferUsage.STREAMING
      );
      m.attribute(0, 0L, POS_SIZE, VERTEX_SIZE);
      int index = 1;
      int offset = POS_SIZE;
      m.attribute(index++, offset, NORM_SIZE, VERTEX_SIZE);
      offset += NORM_SIZE;
      m.attribute(index++, offset, UV_SIZE, VERTEX_SIZE);
      offset += UV_SIZE;
      m.attribute(index++, offset, TPAGE_SIZE, VERTEX_SIZE);
      offset += TPAGE_SIZE;
      m.attribute(index++, offset, CLUT_SIZE, VERTEX_SIZE);
      offset += CLUT_SIZE;
      m.attribute(index++, offset, COLOUR_SIZE, VERTEX_SIZE);
      offset += COLOUR_SIZE;
      m.attribute(index, offset, FLAGS_SIZE, VERTEX_SIZE);
      this.mesh = m;
      this.obj = new MeshObj(this.name, new Mesh[] { m }, false);
    } else {
      final float[] backing = this.mesh.vertices();
      if(backing != this.vertices) {
        System.arraycopy(this.vertices, 0, backing, 0, this.vertexCount * VERTEX_SIZE);
      }
      this.mesh.update();
    }
    return this.obj;
  }

  public void delete() {
    if(this.obj != null) {
      this.obj.delete();
      this.obj = null;
      this.mesh = null;
    }
    this.vertexCount = 0;
    this.resetSubframeBlend();
  }
}
