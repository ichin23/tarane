# Brand & License Enforcement Playbook

A lightweight monthly checklist to catch unauthorized clones, paid reskins, or GPL-3.0 violations and take them down cleanly.

## Monthly Check (10 minutes)

Search for `"Tarane"`, `"app.tarane"`, and Tarane's icon on:
1. Google Play Store
2. GitHub (`"app.tarane"` or `"TansenService"`)
3. APKPure / Uptodown / Aptoide

Check two things on any match:
- **Signing certificate SHA-256:** Official releases match `C3:F1:1E:13:70:0B:02:91:96:A3:88:D5:3D:C4:CC:CE:15:69:6B:95:34:7C:F3:E1:60:1E:F6:43:53:E9:98:71` (or F-Droid's official signing key).
- **GPL-3.0 compliance:** Does the distributor preserve attribution (`NOTICE`), disclose changes, and provide full GPL-3.0 source code?

## Takedown Templates

### 1. Google Play Impersonation / Copyright Takedown

Use Google's [Legal Removal Request](https://support.google.com/legal/troubleshooter/1114905) (Google Play → Copyright / Trademark):

> **Subject:** Copyright (GPL-3.0 violation) & Brand Impersonation — Tarane (`app.tarane`)
>
> The listed Android application (`<clone package ID>`) redistributes copyrighted code and/or branding assets from **Tarane** (https://github.com/manish0467/tarane), authored by manish0467 and licensed under GNU GPL-3.0.
>
> The listing violates our rights in the following ways:
> 1. It strips required copyright and license attribution and distributes binaries without providing complete corresponding GPL-3.0 source code (violating GPL-3.0 §4–§6, terminating its license under §8).
> 2. It uses the reserved "Tarane" name and/or app icon in violation of our branding policy (`TRADEMARK.md`), misleading users into believing it is the official app.
>
> Official source repository: https://github.com/manish0467/tarane
> Official release SHA-256 fingerprint: `C3:F1:1E:13:70:0B:02:91:96:A3:88:D5:3D:C4:CC:CE:15:69:6B:95:34:7C:F3:E1:60:1E:F6:43:53:E9:98:71`

### 2. GitHub DMCA Takedown

File at https://support.github.com/contact/dmca-takedown when a repository copies Tarane's code while removing `LICENSE` / `NOTICE` or relicensing it under a proprietary/incompatible license. Cite the original commits in `https://github.com/manish0467/tarane` and GPL-3.0 §4–§5.
