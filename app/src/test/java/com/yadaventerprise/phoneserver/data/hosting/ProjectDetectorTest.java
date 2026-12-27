package com.yadaventerprise.phoneserver.data.hosting;

import static org.junit.Assert.*;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ProjectDetectorTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void detectsStaticSite() throws Exception {
        File dir = files("index.html", "<!doctype html><html></html>",
                "style.css", "body{}", "app.js", "console.log(1)");
        ProjectDetector.Detection d = ProjectDetector.detect(dir, "");
        assertTrue(d.isStatic());
        assertEquals("Static HTML/CSS/JS", d.framework);
        assertEquals("", d.runtime);
        assertEquals("index.html", d.detectedBy);
    }

    @Test
    public void detectsFrontendBuilds() throws Exception {
        assertFrontend("angular.json", "{}", "Angular", "nodejs");
        assertFrontend("astro.config.mjs", "export default {}", "Astro", "nodejs");
        assertFrontend("svelte.config.js", "export default {}", "Svelte", "nodejs");
        assertFrontend("vite.config.ts", "export default {}", "Vue", "nodejs");
        assertFrontend("package.json", "{\"name\":\"x\",\"dependencies\":{\"react\":\"18\"}}",
                "React", "nodejs");
        assertFrontend("tsconfig.json", "{}", "TypeScript", "nodejs");
    }

    @Test
    public void detectsBackendFrameworks() throws Exception {
        assertBackend("package.json", "{\"dependencies\":{\"next\":\"15\"}}",
                "Next.js", "nodejs");
        assertBackend("package.json", "{\"dependencies\":{\"@nestjs/core\":\"10\"}}",
                "NestJS", "nodejs");
        assertBackend("package.json", "{\"dependencies\":{\"express\":\"4\"}}",
                "Express", "nodejs");
        assertBackend("nuxt.config.ts", "export default {}", "Nuxt", "nodejs");
        assertBackend("manage.py", "#!/usr/bin/env python", "Django", "python");
        assertBackend("requirements.txt", "fastapi==0.100", "FastAPI", "python");
        assertBackend("requirements.txt", "flask==3.0", "Flask", "python");
        assertBackend("requirements.txt", "requests==2.0", "Python", "python");
        assertBackend("artisan", "#!/usr/bin/env php", "Laravel", "php");
        assertBackend("wp-config.php", "<?php", "WordPress", "php");
        assertBackend("symfony.lock", "{}", "Symfony", "php");
        assertBackend("pom.xml", "<project><spring-boot/></project>", "Spring Boot", "java");
        assertBackend("build.gradle", "plugins { id 'java' }", "Java", "java");
        assertBackend("go.mod", "module example.com/app", "Go", "go");
        assertBackendFiles("Ruby on Rails", "ruby",
                "Gemfile", "gem 'rails'",
                "config/routes.rb", "Rails.application.routes.draw do end");
        assertBackend("app.csproj", "<Project/>", ".NET", "dotnet");
        assertBackend("Cargo.toml", "[package]", "Rust", "rust");
    }

    @Test
    public void detectionNeverClaimsRuntimeInstallation() throws Exception {
        ProjectDetector.Detection d = ProjectDetector.detect(
                files("package.json", "{\"dependencies\":{\"express\":\"4\"}}"), "");
        assertEquals(ProjectDetector.Kind.BACKEND, d.kind);
        assertEquals("nodejs", d.runtime);
        assertEquals("", d.runtimeVersion);
        // Detection alone does not create a runtime or claim availability.
        assertFalse(com.yadaventerprise.phoneserver.data.hosting.runtime.RuntimeRegistry
                .get("nodejs").isAvailable(null));
    }

    @Test
    public void resolvesSubdirectoriesAndRejectsTraversal() throws Exception {
        File root = files("site/index.html", "<h1>Sub</h1>", "index.html", "<h1>Root</h1>");
        ProjectDetector.Detection d = ProjectDetector.detect(root, "site/");
        assertTrue(d.isStatic());
        assertEquals("site/", d.buildDir);
        assertNull(ProjectDetector.resolveSource(root, "../outside"));
        assertNull(ProjectDetector.resolveSource(root, "/etc"));
        assertNotNull(ProjectDetector.resolveSource(root, ""));
    }

    @Test
    public void reportsUnsupportedProjects() throws Exception {
        ProjectDetector.Detection d = ProjectDetector.detect(files("README.md", "hi"), "");
        assertTrue(d.error.contains("No supported manifest"));
    }

    private void assertFrontend(String file, String content, String framework, String runtime)
            throws Exception {
        ProjectDetector.Detection d = ProjectDetector.detect(files(file, content), "");
        assertEquals(file + " -> " + d.framework,
                ProjectDetector.Kind.FRONTEND_BUILD, d.kind);
        assertEquals(framework, d.framework);
        assertEquals(runtime, d.runtime);
        assertFalse(d.buildCommand.isEmpty());
    }

    private void assertBackendFiles(String framework, String runtime, String... pairs)
            throws Exception {
        ProjectDetector.Detection d = ProjectDetector.detect(files(pairs), "");
        assertEquals(java.util.Arrays.toString(pairs),
                ProjectDetector.Kind.BACKEND, d.kind);
        assertEquals(framework, d.framework);
        assertEquals(runtime, d.runtime);
        assertFalse(d.startCommand.isEmpty());
    }

    private void assertBackend(String file, String content, String framework, String runtime)
            throws Exception {
        assertBackendFiles(framework, runtime, file, content);
    }

    private File files(String... pairs) throws Exception {
        File dir = tmp.newFolder("project-" + System.nanoTime());
        for (int i = 0; i < pairs.length; i += 2) {
            File f = new File(dir, pairs[i]);
            if (!f.getParentFile().equals(dir)) {
                assertTrue(f.getParentFile().mkdirs() || f.getParentFile().isDirectory());
            }
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(pairs[i + 1].getBytes(StandardCharsets.UTF_8));
            }
        }
        return dir;
    }
}
