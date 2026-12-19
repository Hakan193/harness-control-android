# Security policy

Please report vulnerabilities privately through **GitHub Security Advisories**: open the "Security" tab of
[this repository](https://github.com/Hakan193/harness-control-android/security) and choose "Report a vulnerability"
(direct link: <https://github.com/Hakan193/harness-control-android/security/advisories/new>). There is no e-mail address for this. Please do not open a public issue for a security problem.

Useful in a report: the version (About screen of the app; for the service the `server` field of `GET /v1/hello`), what you did, what you expected, what happened, and whether a server, a key or a token is affected.
Never send real keys, tokens or passwords; describe where they were exposed instead.

This is a volunteer project. We aim to answer within a week and to publish a fix and an advisory once a fix is available; there is no guaranteed schedule.

Supported: the latest release (0.9.x). The security model (what the app and the service do and do not protect against) is described in the README ("Privacy and security") and in `server/README.md` ("Security notes").
