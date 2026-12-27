package com.yadaventerprise.phoneserver.data.hosting;

import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Detects project type from manifests and configuration files.
 *
 * <p>Detection reports what a project requires; it never claims that a runtime is installed
 * or supported. Runtime availability is decided independently by {@link RuntimeRegistry}.
 */
public final class ProjectDetector {

    public enum Kind {
        STATIC,
        FRONTEND_BUILD,
        BACKEND
    }

    public static final class Detection {
        public Kind kind = Kind.STATIC;
        public String framework = "Static HTML/CSS/JS";
        public String runtime = "";
        public String runtimeVersion = "";
        public String buildCommand = "";
        public String startCommand = "";
        public String buildDir = "";
        public String detectedBy = "";
        public String error = "";

        public boolean isStatic() {
            return kind == Kind.STATIC;
        }

        public JSONObject toJson() {
            JSONObject j = new JSONObject();
            try {
                j.put("kind", kind.name());
                j.put("framework", framework);
                j.put("runtime", runtime);
                j.put("runtimeVersion", runtimeVersion);
                j.put("buildCommand", buildCommand);
                j.put("startCommand", startCommand);
                j.put("buildDir", buildDir);
                j.put("detectedBy", detectedBy);
                j.put("error", error);
            } catch (Exception ignored) {
            }
            return j;
        }
    }

    private ProjectDetector() {
    }

    /** Resolves an optional project subdirectory inside the extracted repository root. */
    public static File resolveSource(File repoRoot, String sourceSubdir) {
        if (repoRoot == null || !repoRoot.isDirectory()) return null;
        if (sourceSubdir == null || sourceSubdir.trim().isEmpty()) return repoRoot;
        String value = sourceSubdir.trim().replace('\\', '/');
        while (value.startsWith("/")) value = value.substring(1);
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (value.isEmpty() || value.contains("..") || value.indexOf('\0') >= 0) return null;
        File resolved = PathGuard.safeResolve(repoRoot, value);
        return resolved != null && resolved.isDirectory() && PathGuard.isInside(repoRoot, resolved)
                ? resolved : null;
    }

    public static Detection detect(File root, String sourceSubdir) {
        Detection out = new Detection();
        File dir = resolveSource(root, sourceSubdir);
        if (dir == null || !dir.isDirectory()) {
            out.error = "Project subdirectory does not exist or escapes the repository";
            return out;
        }
        boolean hasPackage = file(dir, "package.json");
        String pkg = hasPackage ? readSmall(fileAt(dir, "package.json"), 128 * 1024) : "";
        String pkgLower = pkg.toLowerCase(Locale.US);

        // ---- Backend applications ----
        if (file(dir, "manage.py") || containsToken(pkgLower, "django")) {
            return backend("Django", "python", "python manage.py runserver 127.0.0.1:${PORT}",
                    "manage.py");
        }
        if (containsToken(pkgLower, "next")) {
            return backend("Next.js", "nodejs", "npm run start", "package.json (next)");
        }
        if (containsToken(pkgLower, "nuxt") || file(dir, "nuxt.config.js")
                || file(dir, "nuxt.config.ts") || file(dir, "nuxt.config.mjs")) {
            return backend("Nuxt", "nodejs", "npm run start", "nuxt.config / package.json (nuxt)");
        }
        if (containsToken(pkgLower, "@nestjs/core")) {
            return backend("NestJS", "nodejs", "npm run start", "package.json (@nestjs/core)");
        }
        if (containsToken(pkgLower, "\"express\"") || containsToken(pkgLower, "'express'")) {
            return backend("Express", "nodejs", "npm run start", "package.json (express)");
        }
        if (containsToken(pkgLower, "fastapi") || (file(dir, "requirements.txt")
                && readSmall(fileAt(dir, "requirements.txt"), 32 * 1024)
                        .toLowerCase(Locale.US).contains("fastapi"))) {
            return backend("FastAPI", "python",
                    "uvicorn main:app --host 127.0.0.1 --port ${PORT}", "FastAPI manifest");
        }
        if (containsToken(pkgLower, "flask") || (file(dir, "requirements.txt")
                && readSmall(fileAt(dir, "requirements.txt"), 32 * 1024)
                        .toLowerCase(Locale.US).contains("flask"))) {
            return backend("Flask", "python",
                    "flask run --host 127.0.0.1 --port ${PORT}", "Flask manifest");
        }
        if (file(dir, "manage.py") || file(dir, "requirements.txt")
                || file(dir, "pyproject.toml") || file(dir, "Pipfile")) {
            return backend("Python", "python", "python app.py", "Python manifest");
        }
        if (file(dir, "artisan") || file(dir, "composer.json")
                && readSmall(fileAt(dir, "composer.json"), 32 * 1024)
                        .toLowerCase(Locale.US).contains("laravel")) {
            return backend("Laravel", "php",
                    "php artisan serve --host=127.0.0.1 --port=${PORT}", "artisan / composer.json");
        }
        if (file(dir, "symfony.lock") || file(dir, "wp-config.php")) {
            String framework = file(dir, "wp-config.php") ? "WordPress" : "Symfony";
            String start = framework.equals("WordPress")
                    ? "php -S 127.0.0.1:${PORT}" : "php -S 127.0.0.1:${PORT} -t public";
            return backend(framework, "php", start, framework.equals("WordPress")
                    ? "wp-config.php" : "symfony.lock");
        }
        if (file(dir, "pom.xml") || file(dir, "build.gradle")) {
            String buildFile = readSmall(fileAt(dir, "pom.xml"), 128 * 1024) + "\n"
                    + readSmall(fileAt(dir, "build.gradle"), 128 * 1024);
            boolean spring = buildFile.toLowerCase(Locale.US).contains("spring");
            return backend(spring ? "Spring Boot" : "Java", "java",
                    "java -jar app.jar", spring ? "pom.xml/build.gradle (spring)" : "JVM manifest");
        }
        if (file(dir, "go.mod")) {
            return backend("Go", "go", "go run .", "go.mod");
        }
        if (file(dir, "Gemfile") && fileAt(dir, "config/routes.rb") != null) {
            return backend("Ruby on Rails", "ruby", "rails server -b 127.0.0.1 -p ${PORT}",
                    "Gemfile + config/routes.rb");
        }
        if (file(dir, "global.json") || containsExtension(dir, ".csproj")
                || containsExtension(dir, ".sln")) {
            return backend(".NET", "dotnet", "dotnet run --urls http://127.0.0.1:${PORT}",
                    ".NET project file");
        }
        if (file(dir, "Cargo.toml")) {
            return backend("Rust", "rust", "cargo run", "Cargo.toml");
        }

        // ---- Frontend build projects ----
        if (file(dir, "angular.json")) {
            return frontend("Angular", "nodejs", "npm run build", "dist", "angular.json");
        }
        if (file(dir, "astro.config.mjs") || file(dir, "astro.config.ts")
                || containsToken(pkgLower, "\"astro\"")) {
            return frontend("Astro", "nodejs", "npm run build", "dist", "astro config / package.json");
        }
        if (file(dir, "svelte.config.js") || file(dir, "svelte.config.ts")
                || containsToken(pkgLower, "\"svelte\"")) {
            return frontend("Svelte", "nodejs", "npm run build", "build", "svelte config / package.json");
        }
        if (containsToken(pkgLower, "\"vue\"") || file(dir, "vite.config.js")
                || file(dir, "vite.config.ts")) {
            return frontend("Vue", "nodejs", "npm run build", "dist", "vite config / package.json (vue)");
        }
        if (containsToken(pkgLower, "\"react\"") || containsToken(pkgLower, "react-scripts")) {
            return frontend("React", "nodejs", "npm run build", "build", "package.json (react)");
        }
        if (file(dir, "tsconfig.json") || containsExtension(dir, ".ts") || containsExtension(dir, ".tsx")) {
            return frontend("TypeScript", "nodejs", "npm run build", "dist",
                    "tsconfig.json / TypeScript sources");
        }
        if (hasPackage && containsToken(pkgLower, "\"scripts\"")) {
            return frontend("Node.js frontend", "nodejs", "npm run build", "dist", "package.json scripts");
        }

        // ---- Static websites ----
        if (file(dir, "index.html")) {
            out.kind = Kind.STATIC;
            out.framework = "Static HTML/CSS/JS";
            out.runtime = "";
            out.runtimeVersion = "";
            out.buildCommand = "";
            out.startCommand = "";
            out.buildDir = sourceSubdir == null || sourceSubdir.trim().isEmpty()
                    ? "" : sourceSubdir.trim().replace('\\', '/');
            out.detectedBy = "index.html";
            return out;
        }
        out.error = "No supported manifest or index.html found in the selected directory";
        return out;
    }

    private static Detection backend(String framework, String runtime, String startCommand, String by) {
        Detection d = new Detection();
        d.kind = Kind.BACKEND;
        d.framework = framework;
        d.runtime = runtime;
        d.buildCommand = "";
        d.startCommand = startCommand;
        d.buildDir = "";
        d.detectedBy = by;
        return d;
    }

    private static Detection frontend(String framework, String runtime, String buildCommand,
                                      String buildDir, String by) {
        Detection d = new Detection();
        d.kind = Kind.FRONTEND_BUILD;
        d.framework = framework;
        d.runtime = runtime;
        d.buildCommand = buildCommand;
        d.startCommand = "";
        d.buildDir = buildDir;
        d.detectedBy = by;
        return d;
    }

    private static boolean file(File dir, String name) {
        return fileAt(dir, name) != null;
    }

    private static File fileAt(File dir, String relative) {
        if (dir == null || relative == null) return null;
        File f = PathGuard.safeResolve(dir, relative);
        return f != null && f.isFile() && PathGuard.isInside(dir, f) ? f : null;
    }

    private static boolean containsToken(String content, String token) {
        return content.contains(token);
    }

    private static boolean containsExtension(File dir, String suffix) {
        File[] children = dir.listFiles();
        if (children == null) return false;
        for (File child : children) {
            if (child.isFile() && child.getName().toLowerCase(Locale.US).endsWith(suffix)) return true;
        }
        return false;
    }

    private static String readSmall(File file, int maxBytes) {
        if (file == null || !file.isFile()) return "";
        try (java.io.FileInputStream in = new java.io.FileInputStream(file);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1 && out.size() < maxBytes) {
                out.write(buf, 0, Math.min(n, maxBytes - out.size()));
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
