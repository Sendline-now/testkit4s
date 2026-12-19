package testkit4s.testcontainers

enum Readiness:
  case Ports
  case LogLine(pattern: String, times: Int = 1)
  case Http(port: Int, path: String, status: Int = 200)
  case Command(shell: String)
