package com.nox.client;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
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

import static com.nox.client.Modules.*;

/** Motion blur, colour saturation and grading. Runs after the world and before the HUD, so text stays sharp. */
public final class Picture {
	private static final RenderPipeline BLEND = pipeline("blend", "NowSampler", "BeforeSampler");
	private static final RenderPipeline GRADE = pipeline("grade", "NowSampler");
	private static MappableRingBuffer values;
	/** The previous picture, and one to work in. */
	private static RenderTarget before, work;
	private static long last;

	private Picture() {}

	private static RenderPipeline pipeline(String name, String... samplers) {
		var b = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
			.withLocation(Nox.id("pipeline/" + name))
			.withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
			.withFragmentShader(Nox.id("post/" + name))
			.withUniform("NoxPicture", UniformType.UNIFORM_BUFFER);
		for (String s : samplers) b.withSampler(s);
		return b.build();
	}

	public static void draw() {
		boolean colours = GRADING.on || VIVID.on;
		if (!BLUR.on && !colours) {
			free();
			return;
		}
		RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
		if (work == null || work.width != main.width || work.height != main.height) {
			free();
			work = new TextureTarget("Nox work", main.width, main.height, false);
			before = new TextureTarget("Nox before", main.width, main.height, false);
			last = 0;
		}
		if (values == null) values = new MappableRingBuffer(() -> "Nox picture", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 32);

		long now = System.nanoTime();
		double dt = (now - last) / 1e9;
		last = now;
		// The same short trail at any FPS: at full strength it fades in 40 ms. After a pause the old picture no longer fits.
		float keep = BLUR.on && dt < 0.25 ? (float) Math.exp(-dt / (0.0004 * BLUR_STRENGTH.get())) : 0;

		CommandEncoder gpu = RenderSystem.getDevice().createCommandEncoder();
		try (GpuBuffer.MappedView view = gpu.mapBuffer(values.currentBuffer(), false, true)) {
			Std140Builder.intoBuffer(view.data())
				.putVec4(GRADE_COLOUR.r(), GRADE_COLOUR.g(), GRADE_COLOUR.b(), GRADING.on ? GRADE_TINT.get() / 100 : 0)
				.putVec4(VIVID.on ? VIVID_AMOUNT.get() / 100 : 1, GRADING.on ? GRADE_CONTRAST.get() / 100 : 1, GRADING.on ? GRADE_BRIGHTNESS.get() / 100 : 1, keep);
		}
		if (BLUR.on) pass(gpu, BLEND, main, before, work);
		else copy(gpu, main, work);
		if (colours) pass(gpu, GRADE, work, null, main);
		else copy(gpu, work, main);
		RenderTarget swap = before;
		before = work;
		work = swap;
		values.rotate();
	}

	private static void pass(CommandEncoder gpu, RenderPipeline pipeline, RenderTarget now, RenderTarget old, RenderTarget to) {
		var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		try (RenderPass pass = gpu.createRenderPass(() -> "Nox picture", to.getColorTextureView(), OptionalInt.empty())) {
			pass.setPipeline(pipeline);
			pass.setUniform("NoxPicture", values.currentBuffer());
			pass.bindTexture("NowSampler", now.getColorTextureView(), sampler);
			if (old != null) pass.bindTexture("BeforeSampler", old.getColorTextureView(), sampler);
			pass.draw(0, 3);
		}
	}

	private static void copy(CommandEncoder gpu, RenderTarget from, RenderTarget to) {
		gpu.copyTextureToTexture(from.getColorTexture(), to.getColorTexture(), 0, 0, 0, 0, 0, from.width, from.height);
	}

	private static void free() {
		if (work == null) return;
		work.destroyBuffers();
		before.destroyBuffers();
		work = before = null;
	}
}
