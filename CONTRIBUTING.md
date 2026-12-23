# Contributing to Books-API

Thanks for considering a contribution. Bug fixes, API improvements, tests, documentation, and improvements to the developer playground are welcome.

## Find and claim work

Choose an issue that is open and unassigned:

- [Good first issues](https://github.com/Aaqibhafeezkhan/Books-API/issues?q=is%3Aissue+is%3Aopen+no%3Aassignee+label%3A%22good+first+issue%22) are intended as approachable starting points.
- [Help wanted](https://github.com/Aaqibhafeezkhan/Books-API/issues?q=is%3Aissue+is%3Aopen+no%3Aassignee+label%3A%22help+wanted%22) highlights work where maintainers are inviting contributions.
- [All open, unassigned issues](https://github.com/Aaqibhafeezkhan/Books-API/issues?q=is%3Aissue+is%3Aopen+no%3Aassignee) shows the current backlog.

Before implementing a change:

1. Check that the issue is open and unassigned.
2. Check that no active pull request already addresses it.
3. Comment on the issue with a short description of your proposed approach.
4. Wait for maintainer feedback when the scope or API behavior is unclear.

Keep one focused issue per pull request. Link the issue in the pull request description, for example with `Closes #123`.

## Local setup

Requirements:

- Java 17
- Maven

Fork the repository, clone your fork, and run the test suite:

```bash
git clone https://github.com/<your-github-username>/Books-API.git
cd Books-API
mvn test
```

Start the application locally:

```bash
mvn spring-boot:run
```

The API and browser playground are served at `http://localhost:8080`.

Build the application:

```bash
mvn clean package
```

## Project layout

- `src/main/java/com/example/booksapi/controller/` contains the REST controller.
- `src/main/java/com/example/booksapi/service/` contains the Open Library integration and response mapping.
- `src/main/java/com/example/booksapi/model/` contains request and response models.
- `src/main/java/com/example/booksapi/config/` contains HTTP, cache, and exception configuration.
- `src/main/resources/static/` contains the browser playground.
- `src/test/java/` contains automated tests.

## Making a change

- Follow the existing Java and Spring Boot patterns.
- Keep changes focused and avoid unrelated refactoring.
- Preserve the public API contract unless the issue explicitly calls for a change.
- Add or update tests for behavior changes, including validation and upstream failure cases where relevant.
- Do not commit API keys, credentials, local environment files, or other secrets.
- Update the README when API behavior, configuration, local setup, or deployment instructions change.

## Pull requests

A useful pull request explains:

- The problem and intended behavior.
- The implementation and any API compatibility considerations.
- The related issue.
- The tests you added or ran.

Run `mvn test` before opening a pull request and report validation accurately. Keep the pull request small enough to review.
