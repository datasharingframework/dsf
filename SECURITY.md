# Security Policy

Explanations of the security architecture of the Data Sharing Framework (DSF) can be found at [dsf.dev/security](https://dsf.dev/security/).

## Supported Versions

Security fixes are provided only for the latest minor release (e.g. 2.1.x). Older minor releases and previous major versions are not supported. We strongly recommend always running the latest DSF release and the latest versions of your process plugins.

| Version | Supported |
|---|---|
| 2.1.x | ✅ |
| 2.0.x | ❌ please upgrade to 2.1.x |
| 1.x and older | ❌ please upgrade to 2.1.x |

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues, discussions, or pull requests.**

Instead, send an e-mail to **[dsf-security@hs-heilbronn.de](mailto:dsf-security@hs-heilbronn.de)**. You can encrypt your message with S/MIME using this [certificate chain](SECURITY_CERTIFICATE.pem).

Please include, if possible:

- a description of the vulnerability and its potential impact,
- affected versions and components,
- steps to reproduce or a proof of concept.

Please do not access or modify data that does not belong to you, and keep the vulnerability confidential until a fix has been released (*Coordinated Vulnerability Disclosure*).

## Contributing a Security Fix

If you would like to provide a fix for a vulnerability, **do not open a public pull request**, this would disclose the vulnerability before a release is available. Instead:

1. **Report first:** Send your report by e-mail as described above and mention that you would like to contribute a fix.
2. **Private fork:** The maintainers create a draft [GitHub Security Advisory](https://github.com/datasharingframework/dsf/security/advisories) and a *temporary private fork* of the repository, and invite you as a collaborator.
3. **Develop and review:** Push your fix to a branch in the private fork and open a pull request there. Review takes place privately. GitHub Actions do not run in temporary private forks, please run the full Maven build and tests locally.
4. **Release:** The maintainers merge the fix into a `hotfix/<version>` branch, publish the release, and then publish the advisory. You will be credited in the advisory, if you wish.

## What You Can Expect

- **Acknowledgement** of your report, usually within **48 hours**.
- **Assessment** and severity classification by the maintainers.
- **Updates** on our progress until the issue is resolved.
- **Fix and disclosure:** We aim to release a fix and publish an advisory within **90 days**. We coordinate the timing with you.
- **Credit** in the advisory, if you wish.

We will not take legal action against anyone who reports vulnerabilities in good faith and in accordance with this policy.

## How We Communicate Security Fixes

Security fixes are announced with the release notes, via the DSF communication channels (GitHub Discussions, MII Zulip), and where applicable as a [GitHub Security Advisory](https://github.com/datasharingframework/dsf/security/advisories).

Each announcement states the severity and the recommended action:

| Severity | Meaning | Recommended action |
|---|---|---|
| **Critical** | Likely exploitable, severe impact | Update immediately (within 24 hours) |
| **High** | Exploitation plausible | Update within 72 hours |
| **Medium** | Limited impact or special preconditions | Update in your next maintenance window |
| **Low** | Hardening / defense in depth | Update with the next regular release |

Technical details of a vulnerability are published only after operators have had time to update.

## Questions

For questions about this policy or the security of the DSF, contact [dsf-security@hs-heilbronn.de](mailto:dsf-security@hs-heilbronn.de).
