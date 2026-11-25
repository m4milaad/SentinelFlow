# Instructions for coding assistants

Read [CONTRIBUTING.md](../CONTRIBUTING.md) first. It says where things are, what is easy to miss and which checks must pass.

- Java 25 and Spring Boot 4 with Jackson 3 (`tools.jackson`, not `com.fasterxml.jackson`). Warnings are errors.
- Look for something that exists before you add a class: `SavedMap` and `SharedStore` for saved data, `ApiException` for errors of an endpoint, `TestHttp` for calls in tests.
- Use records and constructor injection. No new dependency without a reason in the pull request.
- Do not change paths, fields or status codes of the API, or the names of fields saved in Redis.
- Never lower a coverage limit, and never ignore a finding of a scanner, to get a green pipeline.
- No secrets in code, tests, logs or docs. Tests create their own.
