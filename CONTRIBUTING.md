# Contributing to AnhyLibAPI

For a bug report, [open an issue](https://github.com/AnhyDev/AnhyLibAPI/issues/new) with the server software and build, Java version, ProtocolLib version, AnhyLibAPI tag or commit, and affected plugins. Include steps to reproduce, expected behavior and a short redacted log excerpt. For sensitive reports, follow [SECURITY.md](SECURITY.md).

## Local build

Use JDK 21 and Maven. Check `mvn -version` to confirm which JDK Maven uses.

```sh
git clone https://github.com/AnhyDev/AnhyLibAPI.git
cd AnhyLibAPI
mvn clean package
```

Maven runs the tests and produces `target/AnhyLibAPI.jar`. Run `mvn test` for a shorter feedback cycle or `mvn clean verify` to include the JavaDoc phase.

## Test a change

- Add a regression test when a failure can be reproduced without a running server.
- For server behavior, use a disposable server with ProtocolLib and a dependent plugin. Check startup, the affected feature and shutdown. Use synthetic server metadata because [startup reporting](MONITORING.md) can send it to a public service.
- For localization changes, test a saved language and a player without a saved preference.
- For API changes, describe how existing plugins are affected and include a migration example if needed.

## Submit a pull request

Branch from `main`, keep the change focused and describe what you tested. Mention any checks you could not run. Update the relevant examples and [changelog](CHANGELOG.md) when behavior changes. Leave build outputs, local server data and credentials out of the patch.
