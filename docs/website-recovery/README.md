# Separate Firebase website link (review only)

The production source checkout has no Firebase landing-page index, only assets.
The archived Relaxia-3D-Website-With-APK.zip has a matching `public/index.html`.
The archive's APK is outdated (11.7.8): **do not deploy or replace the current site with it**.

1. Back up the currently deployed website source, not the old archive.
2. After backend deployment, confirm the new HTTPS route returns 200, and verify
   real SMTP delivery of an authorized test account.
3. Apply the link with the script:
   `python3 docs/website-recovery/install-recovery-link.py /path/to/current/public`
   By default, the link is hidden to prevent broken public navigation; using
   `--enable` exposes it after the route is verified.
4. Test the existing download link and the new recovery link on mobile.
5. Only deploy the updated Firebase site after approval. This script does not
   deploy, modify APKs, change domain/DNS, or add credentials.

The link targets the same verified Railway service source (no unverified auth
subdomain or Firebase cross-origin endpoint). Change this target only if the
backend route has actually migrated to a verified custom HTTPS origin.
