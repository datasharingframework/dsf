# Contribute Code

Your code can make a difference for the Data Sharing Framework (DSF). Contributions of any size, fixes, tests, scripts, or new features are welcome. For general information on how to contribute, see [CONTRIBUTING.md](./CONTRIBUTING.md).

## Setting up the Project

| Requirement | Notes |
|---|---|
| **Java JDK 25** | Required to build the project. |
| **Maven ≥ 3.6.3** | Build and dependency management. |
| **Docker** | Used for database tests and more complex test setups. |

Build the project with:

```
mvn clean install -Dgpg.skip
```

`-Dgpg.skip` skips artifact signing, which is only needed for official releases.

## Code Style

Import our formatter configuration into your IDE:

* [Eclipse](https://github.com/datasharingframework/dsf/blob/main/src/main/resources/formatter/eclipse-formatter-config.xml): *Preferences → Java → Code Style → Formatter → Import*
* [IntelliJ](https://github.com/datasharingframework/dsf/blob/main/src/main/resources/formatter/intellij-formatter-config.xml): *Settings → Editor → Code Style → Java → ⚙ → Import Scheme → IntelliJ*

Before pushing, format your code with:

```
mvn compile -Pformat-and-sort
```

Pull requests that do not follow the code style will not be merged.

## Branching

We use [git-flow](https://www.atlassian.com/git/tutorials/comparing-workflows/gitflow-workflow):

| Branch | Purpose |
|---|---|
| `main` | Released versions only |
| `develop` | Current development, **target this branch for your pull request** |
| `issue/<issue-number>_<short_description>` | Your work on a specific issue, e.g. `issue/411_duplicate_property_key` |
| `hotfix/<version>`, `release/<version>` | Created by maintainers only |

## Workflow

1. **Issue first:** Create an issue or comment on an existing one to say you want to work on it. For larger changes, wait for a maintainer to confirm the approach.
2. **Fork and branch:** Fork the repository and create an `issue/...` branch from `develop`.
3. **Early feedback (optional):** Open a *draft* pull request at any time if you want feedback. Feel free to mention a maintainer if nobody has responded after a few days.
4. **Pull request:** When your change is ready, mark the pull request as *ready for review* and fill in the template.
5. **Review and merge:** A maintainer reviews, may request changes, and merges once everything is fine.

## Review Rules

We use a simplified version of [Ship / Show / Ask](https://martinfowler.com/articles/ship-show-ask.html):

| Mode | Who | When |
|---|---|---|
| **Ask**, review required before merge | All contributors | Default for every contribution |
| **Show**, merge, then inform | Maintainers | Routine changes with low risk |
| **Ship**, merge directly | Maintainers | Trivial changes only (typos, comments, dependency updates with green CI) |

**Security-relevant changes are, as a rule, reviewed by a second maintainer**, regardless of who submits them. This includes authentication, authorization, certificate handling, cryptography, and the processing of personal data. Where this is not possible (e.g. urgent security fixes), the change is documented in the pull request and reviewed afterwards.

**Fixes for vulnerabilities** are never developed in public branches or pull requests. They are developed in a temporary private fork linked to a GitHub Security Advisory, see [SECURITY.md](./SECURITY.md#contributing-a-security-fix).

## Data Protection in Development

The DSF and its process plugins are used to transmit sensitive personal data. Therefore:

- **No development with real personal data.** Always use synthetic or anonymized data.
- **No personal data in repositories**, not even temporarily, and not in local branches that might be pushed.
- **Check log files** for personal or sensitive data before attaching them to issues, pull requests, or examples.
