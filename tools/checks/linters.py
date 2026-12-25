# Pinned linters installed on GitHub's Linux machines.

# Newest releases as of implementation (2026-09-17).
# make doctor uses the same versions as its minimum for actionlint and ShellCheck.

LINTERS = (
    {
        "name": "actionlint",
        "version": "1.7.12",
        "url": "https://github.com/rhysd/actionlint/releases/download/v1.7.12/actionlint_1.7.12_linux_amd64.tar.gz",
        "sha256": "8aca8db96f1b94770f1b0d72b6dddcb1ebb8123cb3712530b08cc387b349a3d8",
        "archive": "tar.gz",
        "binary": "actionlint",
    },
    {
        "name": "shellcheck",
        "version": "0.11.0",
        "url": "https://github.com/koalaman/shellcheck/releases/download/v0.11.0/shellcheck-v0.11.0.linux.x86_64.tar.xz",
        "sha256": "8c3be12b05d5c177a04c29e3c78ce89ac86f1595681cab149b65b97c4e227198",
        "archive": "tar.xz",
        "binary": "shellcheck",
        "member": "shellcheck-v0.11.0/shellcheck",
    },
    {
        "name": "gitleaks",
        "version": "8.30.1",
        "url": "https://github.com/gitleaks/gitleaks/releases/download/v8.30.1/gitleaks_8.30.1_linux_x64.tar.gz",
        "sha256": "551f6fc83ea457d62a0d98237cbad105af8d557003051f41f3e7ca7b3f2470eb",
        # The shop in browsers needs it too, and runs on an ARM machine, as the servers will.
        "arm64": {
            "url": "https://github.com/gitleaks/gitleaks/releases/download/v8.30.1/gitleaks_8.30.1_linux_arm64.tar.gz",
            "sha256": "e4a487ee7ccd7d3a7f7ec08657610aa3606637dab924210b3aee62570fb4b080",
        },
        "archive": "tar.gz",
        "binary": "gitleaks",
    },
    {
        "name": "oasdiff",
        "version": "1.46.0",
        "url": "https://github.com/oasdiff/oasdiff/releases/download/v1.46.0/oasdiff_1.46.0_linux_amd64.tar.gz",
        "sha256": "f426537c8798109d096d2b72e63b02bfcc1de03f3b732c215032b872f76b39c9",
        "archive": "tar.gz",
        "binary": "oasdiff",
    },
    {
        "name": "hadolint",
        "version": "2.17.0",
        "url": "https://github.com/hadolint/hadolint/releases/download/v2.17.0/hadolint-linux-x86_64",
        "sha256": "f6b18723466c74b16396a3d9a7018a7822592978a7246ddb6f4e2de1357706b3",
        # The program itself, without an archive around it.
        "archive": None,
        "binary": "hadolint",
    },
    {
        "name": "osv-scanner",
        "version": "2.8.0",
        "url": "https://github.com/google/osv-scanner/releases/download/v2.8.0/osv-scanner_linux_amd64",
        "sha256": "8ef2f8645e489d8801cfa658c6e7baca2a51e8972170a09e80bedd4ccb768494",
        # The program itself, without an archive around it.
        "archive": None,
        "binary": "osv-scanner",
    },
)
