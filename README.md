# MoonBit Unofficial

An unofficial community plugin for [MoonBit](https://www.moonbitlang.com). It targets IntelliJ IDEA 2026.2 (build 262) and later.

## Features

| Feature | Provided by |
|---|---|
| Highlighting, color settings, brace and quote matching, commenting, folding | plugin |
| Structure view, **New > MoonBit File** | plugin |
| **New Project** wizard | `moon new` |
| Run configurations, gutter run icons, test results tree | `moon run`, `test`, `build`, `check` |
| Structural syntax errors (brackets, literals, declaration headers) | plugin |
| `moon.pkg` and `moon.mod` errors (saved files, one at a time) | `moon check --dry-run` |
| Full syntax and type errors, warnings, quick fixes | `moon-lsp` |
| Highlighting usages of the name under the caret (current file) | `moon-lsp` |
| Completion, hover, signature help, inlay hints, go to definition, references, rename | `moon-lsp` |
| Reformat Code | `moonfmt` |
| Complete Current Statement (Smart Enter): closes `(` and `[`, adds `{ }` after `if`, `for`, `fn` and similar headers | plugin |

File types: `.mbt`, `.mbtp`, `.mbtx`, `.mbti`, `moon.pkg`, `moon.mod`, `moon.work`.
The older `moon.pkg.json` and `moon.mod.json` files stay JSON.

## New project

Choose **File > New > Project**, then **MoonBit**.

- **Module name.** Follows the project name until you change it. It must start with a letter or
  underscore, and contain only ASCII letters, digits, dashes and underscores.
- **User name.** Optional. It is the first part of the module name, as in `alice/hello`.

The files are the template from your installed `moon new`. The wizard's own **Create Git repository**
option controls Git. Existing files are not overwritten, except that an existing `.gitignore` gains any
missing lines. Nothing is added to a directory that already holds a MoonBit project.

## Running and testing

- **Gutter icons** appear beside `fn main` and each top-level `test` block.
- **Right-click** a `.mbt` file to run its `main` or its tests. Right-click a package folder to test
  it, or the project folder to run all tests.
- **Run > Edit Configurations > MoonBit** chooses the command (run, test, build or check), path,
  target, `moon` options and program arguments. Build and check have no gutter or right-click entry.

Open files are saved before `moon` starts. Test results appear as a tree, grouped by file, and
double-clicking a result opens its test.

Positions in the output are links. These include the full paths in compiler messages and the shorter
paths in assertion failures, such as `src/a_test.mbt:3:7-3:20@user/module`. A short path is linked
only if its module is inside the working directory, so positions in dependencies are not linked.

A single test is run by its position in the file. A named test is found again by name if the file has
changed. An unnamed test is run by its saved position, so adding a test above it changes which one
runs.

The tree is read from the text that `moon test -v` prints. `MoonBitRunLogicTest` runs the installed
`moon` to catch a change in that format.

Not supported: debugging, coverage, rerunning only failed tests, test durations, running a single
documentation test, and run icons for `.mbtx` scripts. Skipped tests don't appear in the tree. Output
printed by a test is shown, but not assigned to that test.

## Settings

**Settings > Languages & Frameworks > MoonBit**

- **Toolchain directory.** If empty, the plugin uses `MOON_HOME`, then `~/.moon`, then `PATH`.
- **Paths to `moon`, `moonc`, `moon-lsp` and `moonfmt`.** These are optional. Overrides for `moon`,
  `moonc` and `moonfmt` reach the language server as `MOON_OVERRIDE`, `MOONC_OVERRIDE` and
  `MOONFMT_OVERRIDE`.
- **Validation.** **Apply** saves nothing if the toolchain directory is missing or a tool path is not
  an executable file.
- **Check Toolchain.** Shows which tools were found and their versions.
- **Language server, semantic highlighting and inlay hint switches.**
- **Configuration file check switch.** The check runs only in trusted projects. It writes nothing to
  the project, and does not fetch dependencies. Its messages are plain text, so a MoonBit upgrade can
  change them; `MoonConfigCheckTest` runs the installed `moon` to catch that.

The settings apply to the whole IDE, because tool paths belong to the machine.

The language server starts in the outermost `moon.work` directory above the open file, otherwise the
nearest `moon.mod`, otherwise the outermost `moon.pkg`.

## Building

You need JDK 25.

Build against an installed IDE (no IDE download):

```bash
./gradlew buildPlugin -PplatformLocalPath="/Applications/IntelliJ IDEA.app"
```

To make that the default, set `platformLocalPath` in `gradle.properties`. Without it, Gradle downloads
the `platformVersion` IDE.

The plugin is written to `build/distributions/`. Install it with
**Settings > Plugins > gear icon > Install Plugin from Disk**.

Run a sandbox IDE with the plugin:

```bash
./gradlew runIde -PplatformLocalPath="/Applications/IntelliJ IDEA.app"
```

Test, including a check that the parser reports nothing on real MoonBit code:

```bash
./gradlew test -PplatformLocalPath="/Applications/IntelliJ IDEA.app" -PmoonbitCorpus="$HOME/.moon/lib/core"
```

Without `-PmoonbitCorpus`, the real-code check scans no files and passes.

Run JetBrains' Plugin Verifier:

```bash
./gradlew verifyPlugin -PplatformLocalPath="/Applications/IntelliJ IDEA.app"
```

## Releasing

`.github/workflows/release.yml` runs when you push a `v*` tag. It tests, verifies, builds and signs
the plugin, then creates a GitHub release with the signed zip. A failed step fails the run.

1. Set `pluginVersion` in `gradle.properties`, and commit it.
2. Tag that commit with the same version, for example `v0.1.0`, and push the tag.

Repository setup:

| Name | Kind | Needed for |
|---|---|---|
| `CERTIFICATE_CHAIN`, `PRIVATE_KEY`, `PRIVATE_KEY_PASSWORD` | secret | [signing](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html) |
| `PUBLISH_TOKEN` | secret | publishing to JetBrains Marketplace |
| `PUBLISH_TO_MARKETPLACE` | variable | set to `true` to publish |

The first Marketplace upload must be
[done by hand](https://plugins.jetbrains.com/docs/intellij/publishing-plugin.html). Leave
`PUBLISH_TO_MARKETPLACE` unset until then.

The workflow installs the latest MoonBit, so a MoonBit upgrade can fail a release's tests.

## Design

The parser (`lang/MoonBitParser.kt`) is deliberately structural. It reads top-level declarations and
nested brackets but not expressions. The compiler, through `moon-lsp`, is the authority on everything
else, so the plugin doesn't keep a second copy of a grammar that is still changing.

New top-level declaration forms still need adding to the parser (`extend` was one). After a MoonBit
upgrade, run the test with `-PmoonbitCorpus` to find any.

| Source folder (`src/main/kotlin/dev/moonbit/intellij`) | Contents |
|---|---|
| `lang` | file types, lexer, parser, PSI |
| `highlight`, `editor`, `actions` | editor features |
| `lsp` | `moon-lsp` connection |
| `project` | New Project wizard |
| `run` | run configurations, test results |
| `settings` | toolchain resolution and the settings page |
| `format` | `moonfmt` integration |

## Licence

[MIT](LICENSE). The MoonBit name and icon belong to the MoonBit project.

Permission to use MoonBit icon for project view and the MoonBit name granted by support@moonbitlang.com.
