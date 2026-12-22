// Builds Nox's Minecraft mod and puts it where the launcher picks it up.
// Uses the JDK and Gradle in nox/.tools, so nothing is installed on the PC.
import { execFileSync } from "node:child_process";
import { copyFileSync, mkdirSync, readdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url)), tools = join(here, "..", ".tools");
const find = (start) => {
  const name = readdirSync(tools).find((n) => n.startsWith(start) && !n.includes("home"));
  if (!name) throw new Error(`${start}… is missing from ${tools}`);
  return join(tools, name);
};
const java = find("jdk-"), gradle = find("gradle-");
const launcher = readdirSync(join(gradle, "lib")).find((n) => /^gradle-gradle-cli-main.*\.jar$/.test(n));
execFileSync(join(java, "bin", "java.exe"), ["-cp", join(gradle, "lib", launcher), "org.gradle.launcher.GradleMain", "--console=plain", "build", ...process.argv.slice(2)], {
  cwd: here, stdio: "inherit", env: { ...process.env, JAVA_HOME: java, GRADLE_USER_HOME: join(tools, "gradle-home") },
});
const out = join(here, "..", "src-tauri", "resources");
mkdirSync(out, { recursive: true });
copyFileSync(join(here, "build", "libs", "nox-mod.jar"), join(out, "nox-mod.jar"));
console.log("Ready: src-tauri/resources/nox-mod.jar");
