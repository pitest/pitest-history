**This plugin is looking for a maintainer**

# Pitest History Plugin

Adds support for basic incremental analysis to Pitest.

This functionality was originally included in the main pitest codebase, but has been moved to this plugin
for easier maintenance.

## Usage

Install the plugin as described below. Incremental analysis can then be enabled as described in the 
[Incremental Analysis](https://pitest.org/quickstart/incremental_analysis/) section of the pitest website.

### Maven

```xml
    <plugins>
      <plugin>
        <groupId>org.pitest</groupId>
        <artifactId>pitest-maven</artifactId>
        <version>1.23.0</version>
        <dependencies>
          <dependency>
            <groupId>org.pitest</groupId>
            <artifactId>pitest-history-plugin</artifactId>
            <version>0.0.1</version>
          </dependency>
        </dependencies>
      </plugin>
   </plugins>
```

## Compatibility

The plugin is compiled against one pitest version and loaded at runtime into whichever version your build uses, so compatibility is verified by running it rather than by reading the version number. `scripts/check-pitest-compatibility.sh` installs the plugin built from this repository and runs a small project twice for each version below; the second run must be fully incremental (no tests executed). The `Pitest compatibility` workflow runs the same script in CI.

| Pitest | Verified |
| --- | --- |
| 1.16.2 | yes |
| 1.23.0 | yes |
| 1.25.9 | yes |
| 1.30.2 | yes |

Versions outside this table are untested rather than known to be broken. To check one, run:

```bash
PITEST_VERSIONS="1.31.0" ./scripts/check-pitest-compatibility.sh
```
