# C++ pathfinder service

The pathfinder is a stateless C++20 service with CMake, vendored `cpp-httplib` and `nlohmann/json` headers, and unit and contract tests. It searches the grid supplied by the application. The application owns the game rules and the Java fallback.

Use CMake 3.25 or newer with GCC 13 or Clang 17. From this directory, configure and check a local build with:

```sh
cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build
ctest --test-dir build --output-on-failure
python3 test/test_http.py build/pathfinder_server
```

From the repository root, `docker build -t rpg-pathfinder pathfinder` builds and tests the service with the compiler pinned in the [Dockerfile](Dockerfile). The final Debian runtime uses the `pathfinder` user and the binary's `--healthcheck`.

GitHub builds, smoke-tests and scans the amd64 and arm64 images. The scan checks for fixable high and critical vulnerabilities in each runtime image. The nightly `Pathfinder HTTP benchmark` publishes a CSV with C++ HTTP results for open, maze and unreachable grids at 30×20, 100×100 and 200×200. The [shared contract check](../.github/workflows/ci.yml) compares the Java implementation with the running C++ service. For using the service in a campaign, see the [deployment guide](../deploy/README.md).
