package com.nox.client;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.util.OptionalInt;

/** The blur behind the menu. It works on a quarter-size copy, which costs far less than Minecraft's own blur. */
public final class Glass {
	private static final RenderPipeline SMALLER = pipeline("SMALLER"), ACROSS = pipeline("ACROSS"), DOWN = pipeline("DOWN"), BACK = pipeline("BACK");
	private static MappableRingBuffer values;
	private static RenderTarget one, two;

	private Glass() {}

	private static RenderPipeline pipeline(String step) {
		var b = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
			.withLocation(Nox.id("pipeline/glass_" + step.toLowerCase(java.util.Locale.ROOT)))
			.withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
			.withFragmentShader(Nox.id("post/glass"))
			.withShaderDefine(step)
			.withUniform("NoxGlass", UniformType.UNIFORM_BUFFER)
			.withSampler("NowSampler");
		return (step.equals("BACK") ? b.withBlend(BlendFunction.TRANSLUCENT) : b).build();
	}

	/** Blurs everything drawn so far if Nox's menu is in front. False leaves it to Minecraft. */
	public static boolean draw() {
		float strength = Menu.blur();
		if (strength <= 0) return false;
		RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
		int w = (main.width + 3) / 4, h = (main.height + 3) / 4;
		if (one == null || one.width != w || one.height != h) {
			free();
			one = new TextureTarget("Nox glass 1", w, h, false);
			two = new TextureTarget("Nox glass 2", w, h, false);
		}
		if (values == null) values = new MappableRingBuffer(() -> "Nox glass", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 16);
		CommandEncoder gpu = RenderSystem.getDevice().createCommandEncoder();
		try (GpuBuffer.MappedView view = gpu.mapBuffer(values.currentBuffer(), false, true)) {
			Std140Builder.intoBuffer(view.data()).putVec4(Math.max(0.3f, strength / 4), Math.min(1, strength / 4), 0, 0);
		}
		pass(gpu, SMALLER, main, one);
		pass(gpu, ACROSS, one, two);
		pass(gpu, DOWN, two, one);
		pass(gpu, BACK, one, main);
		values.rotate();
		return true;
	}

	private static void pass(CommandEncoder gpu, RenderPipeline pipeline, RenderTarget from, RenderTarget to) {
		try (RenderPass pass = gpu.createRenderPass(() -> "Nox glass", to.getColorTextureView(), OptionalInt.empty())) {
			pass.setPipeline(pipeline);
			pass.setUniform("NoxGlass", values.currentBuffer());
			pass.bindTexture("NowSampler", from.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			pass.draw(0, 3);
		}
	}

	/** Once the menu is gone, its copies of the picture aren't needed. */
	static void free() {
		if (one == null) return;
		one.destroyBuffers();
		two.destroyBuffers();
		one = two = null;
	}
}
