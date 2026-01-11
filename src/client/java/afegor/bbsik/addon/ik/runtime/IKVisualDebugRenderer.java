package afegor.bbsik.addon.ik.runtime;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.util.List;

/**
 * Renders simple line-based IK debug: solved chain polyline + pole point markers.
 */
public final class IKVisualDebugRenderer
{
    private IKVisualDebugRenderer() {}

    private static final float CHAIN_R = 1F;
    private static final float CHAIN_G = 1F;
    private static final float CHAIN_B = 0F;
    private static final float CHAIN_A = 1F;

    private static final float POLE_R = 1F;
    private static final float POLE_G = 0F;
    private static final float POLE_B = 1F;
    private static final float POLE_A = 1F;

    private static final float POLE_CROSS_SIZE = 0.05f;

    public static void render(MatrixStack stack)
    {
        if (stack == null)
        {
            return;
        }

        render(stack.peek().getPositionMatrix());
    }

    public static void render(Matrix4f positionMatrix)
    {
        List<IKVisualDebugContext.Chain> chains = IKVisualDebugContext.snapshot();
        if (chains.isEmpty() || positionMatrix == null)
        {
            return;
        }

        Matrix4f matrix = new Matrix4f(positionMatrix);

        // BBS UI rendering frequently uses scissor/stencil for clipping. If those tests remain enabled,
        // debug lines might be fully clipped even with depth test disabled. Render as an overlay by
        // temporarily disabling depth/scissor/stencil and depth writes, then restore state.
        boolean wasDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean wasCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean wasBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean wasScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        boolean wasStencil = GL11.glIsEnabled(GL11.GL_STENCIL_TEST);
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        float prevLineWidth = GL11.glGetFloat(GL11.GL_LINE_WIDTH);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);

        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glLineWidth(2.0f);

        RenderSystem.setShader(GameRenderer::getPositionColorProgram);

        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buffer = tess.getBuffer();

        buffer.begin(VertexFormat.DrawMode.LINES, VertexFormats.POSITION_COLOR);

        for (IKVisualDebugContext.Chain chain : chains)
        {
            drawChain(buffer, matrix, chain);
        }

        tess.draw();

        // Restore state.
        GL11.glLineWidth(prevLineWidth);

        if (wasScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
        if (wasStencil) GL11.glEnable(GL11.GL_STENCIL_TEST);

        RenderSystem.depthMask(prevDepthMask);
        RenderSystem.depthFunc(prevDepthFunc);

        if (wasDepthTest) RenderSystem.enableDepthTest();
        if (wasCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        if (wasBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();

        IKVisualDebugContext.clear();
    }

    private static void drawChain(BufferBuilder buffer, Matrix4f matrix, IKVisualDebugContext.Chain chain)
    {
        if (chain == null)
        {
            return;
        }

        List<Vector3f> p = chain.solvedPositions;
        if (p != null && p.size() >= 2)
        {
            for (int i = 0; i < p.size() - 1; i++)
            {
                Vector3f a = p.get(i);
                Vector3f b = p.get(i + 1);
                if (a == null || b == null)
                {
                    continue;
                }

                line(buffer, matrix, a.x, a.y, a.z, b.x, b.y, b.z, CHAIN_R, CHAIN_G, CHAIN_B, CHAIN_A);
            }
        }

        List<IKVisualDebugContext.PolePoint> poles = chain.polePoints;
        if (poles == null || poles.isEmpty())
        {
            return;
        }

        for (IKVisualDebugContext.PolePoint pp : poles)
        {
            if (pp == null || pp.position == null)
            {
                continue;
            }

            drawCross(buffer, matrix, pp.position, POLE_CROSS_SIZE, POLE_R, POLE_G, POLE_B, POLE_A);
        }
    }

    private static void drawCross(BufferBuilder buffer, Matrix4f matrix, Vector3f p, float s, float r, float g, float b, float a)
    {
        line(buffer, matrix, p.x - s, p.y, p.z, p.x + s, p.y, p.z, r, g, b, a);
        line(buffer, matrix, p.x, p.y - s, p.z, p.x, p.y + s, p.z, r, g, b, a);
        line(buffer, matrix, p.x, p.y, p.z - s, p.x, p.y, p.z + s, r, g, b, a);
    }

    private static void line(BufferBuilder buffer, Matrix4f matrix,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float r, float g, float b, float a)
    {
        buffer.vertex(matrix, x1, y1, z1).color(r, g, b, a).next();
        buffer.vertex(matrix, x2, y2, z2).color(r, g, b, a).next();
    }
}
