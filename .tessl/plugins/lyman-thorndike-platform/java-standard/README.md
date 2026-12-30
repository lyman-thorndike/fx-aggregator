# lyman-thorndike-platform/java-standard

The Java stack standard for the migration factory: the rules a Java service in a target repo meets on top of the platform standard. It targets Spring Boot 4 on Java 21, running as a plain runnable jar on Kubernetes and serving `/livez` and `/readyz` on port 8080 as every service in the estate does, and is written with Java EE legacy apps in mind (the first is `ebroker`, IBM DayTrader 7 on Liberty).

| Part | Where | What it is for |
| --- | --- | --- |
| `java-service-standard` skill | `skills/java-service-standard/` | The rules, loaded by agents that assess a Java legacy app or write Java in a target repo |
| Legacy-to-target mapping | `skills/java-service-standard/references/legacy-to-target.md` | What EJB, MDB/JMS, JPA, JSF/JSP, JNDI and `server.xml` each become |
| Verifiers | `skills/java-service-standard/verifiers/` | Eight file-scope `tessl change verify` checks on target-repo source, build files, Spring configuration and tests |
| `review-java-standard` skill | `skills/review-java-standard/` | A Code Review lens for Java pull requests in a target repo |
| Evals | `evals/` | Three scenarios: migrate a session bean, replace a Liberty build and `server.xml`, review a half-migrated MDB |

The platform standard, `lyman-thorndike-platform/platform-standard`, is a separate plugin: the root `Containerfile`, `deploy/`, port 8080, the probe paths, signing and Kyverno are its rules. This one refers to it and repeats none of it.

## Using it in a target repo

Install the plugin, then register the verifiers and the lens. Neither is picked up by installing alone.

**Verifiers.** Add to the target repo's `tessl.json`:

```json
"verify": {
  "groups": {
    "java-standard-source": {
      "path": ".tessl/plugins/lyman-thorndike-platform/java-standard/skills/java-service-standard/verifiers/source/*.json",
      "level": "error",
      "include": ["**/src/main/java/**/*.java"]
    },
    "java-standard-build": {
      "path": ".tessl/plugins/lyman-thorndike-platform/java-standard/skills/java-service-standard/verifiers/build-files/*.json",
      "level": "error",
      "include": ["**/pom.xml", "**/build.gradle", "**/build.gradle.kts", "gradle/libs.versions.toml"]
    },
    "java-standard-config": {
      "path": ".tessl/plugins/lyman-thorndike-platform/java-standard/skills/java-service-standard/verifiers/config/*.json",
      "level": "error",
      "include": ["**/src/main/resources/application*.{yaml,yml,properties}"]
    },
    "java-standard-test": {
      "path": ".tessl/plugins/lyman-thorndike-platform/java-standard/skills/java-service-standard/verifiers/test/*.json",
      "level": "warn",
      "include": ["**/src/test/java/**/*.java"]
    }
  }
}
```

Check the plan with `tessl change verify --dry-run --all --show-files` before the first paid run. The paths assume the plugin's files are present under `.tessl/plugins/`, which is true in a vendored install and after `tessl install` in CI for a managed one.

**Lens.** Add to the target repo's `.tessl-code-review.yml`, after the default lenses:

```yaml
  - ref: lyman-thorndike-platform/java-standard@0.1.0#review-java-standard
    globs:
      - '**/*.java'
      - '**/pom.xml'
      - '**/build.gradle*'
      - '**/src/main/resources/application*'
```

The registry ref works once this plugin is published. Until then, a repo that vendors the plugin points `ref` at the installed copy: `./.tessl/plugins/lyman-thorndike-platform/java-standard/skills/review-java-standard/SKILL.md`.

## Changing the standard

The rules live once, in `skills/java-service-standard/SKILL.md`. A change to a rule usually means a change to the verifier that checks it and sometimes to the lens; make them in the same pull request and bump the version in `.tessl-plugin/plugin.json`. Verifiers stay inside the skill directory, and out of any directory named `build`: `tessl plugin pack` ships only what is under `skills/`, and verify skips `build/` when it looks for verifier files.

Versions and sources are in `skills/java-service-standard/references/sources.md`, last checked 2026-11-16 against Spring Boot 4.1.2.
