package com.nox.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.joml.Matrix3x2f;

import java.util.Arrays;

/** Any number of four-cornered pieces of one picture, drawn in one go. */
final class Mesh implements GuiElementRenderState {
	private float[] points = new float[64];
	private int[] colours = new int[16];
	private int count;
	private Matrix3x2f pose;
	private TextureSetup picture;
	private ScreenRectangle scissor, bounds;

	/** The next corner: where on screen and where in the picture (0 to 1). Every four make one piece. */
	Mesh corner(double x, double y, double u, double v, int argb) {
		if (count == colours.length) {
			points = Arrays.copyOf(points, count * 8);
			colours = Arrays.copyOf(colours, count * 2);
		}
		points[count * 4] = (float) x;
		points[count * 4 + 1] = (float) y;
		points[count * 4 + 2] = (float) u;
		points[count * 4 + 3] = (float) v;
		colours[count++] = argb;
		return this;
	}

	/** The whole picture around a middle. */
	Mesh stamp(double x, double y, double size, int argb) {
		double h = size / 2;
		return corner(x - h, y - h, 0, 0, argb).corner(x - h, y + h, 0, 1, argb).corner(x + h, y + h, 1, 1, argb).corner(x + h, y - h, 1, 0, argb);
	}

	void draw(Draw d, AbstractTexture texture, GpuSampler sampler) {
		if (count == 0) return;
		float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
		for (int i = 0; i < count; i++) {
			left = Math.min(left, points[i * 4]);
			right = Math.max(right, points[i * 4]);
			top = Math.min(top, points[i * 4 + 1]);
			bottom = Math.max(bottom, points[i * 4 + 1]);
			colours[i] = Draw.alpha(colours[i], d.fade);
		}
		pose = new Matrix3x2f(d.g.pose());
		picture = TextureSetup.singleTexture(texture.getTextureView(), sampler);
		scissor = d.g.scissorStack.peek();
		int x = (int) Math.floor(left), y = (int) Math.floor(top);
		bounds = new ScreenRectangle(x, y, (int) Math.ceil(right) - x, (int) Math.ceil(bottom) - y).transformMaxBounds(pose);
		if (scissor != null) bounds = scissor.intersection(bounds);
		if (bounds != null) d.g.guiRenderState.submitGuiElement(this);
	}

	@Override
	public void buildVertices(VertexConsumer to) {
		for (int i = 0; i < count; i++) to.addVertexWith2DPose(pose, points[i * 4], points[i * 4 + 1]).setUv(points[i * 4 + 2], points[i * 4 + 3]).setColor(colours[i]);
	}

	@Override
	public RenderPipeline pipeline() {
		return RenderPipelines.GUI_TEXTURED;
	}

	@Override
	public TextureSetup textureSetup() {
		return picture;
	}

	@Override
	public ScreenRectangle scissorArea() {
		return scissor;
	}

	@Override
	public ScreenRectangle bounds() {
		return bounds;
	}
}
