# Wall Street Edge build status

Wall Street Edge is a separate trading application prototype, not a component of the Specter OS boot path.

It is not currently ready to produce a Windows installer. Its package.json contains only project metadata: it has no pinned Electron/electron-builder dependencies, no npm scripts, and no package-lock.json. The installer script now checks these prerequisites and exits without deleting caches, killing other applications, or relying on a developer-specific absolute path.

The main process, renderer, MT5 bridge, and strategy modules need their own source review and build validation. Trading charts, strategy results, risk controls, and broker connectivity must not be described as verified or simulated orders as real executions. Configure a demo account and validate all order paths before any live use.

The current safe build entry point is:

    .\build-installer.ps1

It currently stops with a clear not-build-ready message. To make this project buildable, add pinned dependencies and an npm lockfile, define a dist script and electron-builder configuration, then build and review the generated installer in its own Windows CI job.
