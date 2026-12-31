package legend.core.renderer;

import legend.core.gpu.Rect4i;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The enemy textures of the 4K pack copy each draw into their own, field by field. They stop at the first final field they do not know. */
class FrenchPackDrawCopyTest {
  private static final Set<Class<?>> COPIED = Set.of(Matrix4f.class, Matrix3f.class, Vector4f.class, Vector3f.class, Vector2f.class, Rect4i.class);
  private static final Set<String> SKIPPED = Set.of("batch", "shader", "shaderOptions", "tempColour", "textures", "lightingBuffer");

  @Test
  void everyFinalFieldCanBeCopied() {
    for(final Class<?> type : new Class<?>[] {QueuedModel.class, QueuedModelBattleTmd.class}) {
      for(final var field : type.getDeclaredFields()) {
        final int modifiers = field.getModifiers();
        if(Modifier.isFinal(modifiers) && !Modifier.isStatic(modifiers) && !SKIPPED.contains(field.getName())) {
          assertTrue(COPIED.contains(field.getType()), type.getSimpleName() + "." + field.getName());
        }
      }
    }
  }
}
