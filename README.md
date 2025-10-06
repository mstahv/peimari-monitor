# Peimari Monitor (Java)

A minimal Java application for Windows 10 that monitors JSON files in a directory and sends them to a REST API endpoint.

## License

This project is licensed under the Apache License 2.0 - see the [LICENSE](LICENSE) file for details.

## Features

- Monitors `c:\Peimari` directory for `.json` files recursively
- Checks every 60 seconds for the last modified JSON file
- Sends file content to `https://pera.paimionrasti.fi/api/online` via HTTP POST
- Includes `X-API-Key` header with configurable API key
- Tracks content hash to avoid sending duplicate data (even if file is modified)
- Handles file locking scenarios with retry logic (3 attempts)
- Uses Java 17+ HttpClient for HTTP requests

## Requirements

- Java 17 or later
- Maven 3.6+ (for building)

## Building

```bash
mvn clean package
```

This creates an executable JAR with all dependencies at `target/peimari-monitor-1.0.0.jar`

## Running

Configuration can be provided in two ways:

1. **Properties file** (recommended for production):
Create a `peimari-monitor.properties` file next to the JAR:
```bash
cat > peimari-monitor.properties << EOF
monitor.directory=c:\\Peimari
api.endpoint=https://pera.paimionrasti.fi/api/online
api.key=your-api-key-here
EOF
java -jar target/peimari-monitor-1.0.0.jar
```

2. **Command line argument** (API key only, overrides properties file):
```bash
java -jar target/peimari-monitor-1.0.0.jar YOUR_API_KEY
```

An example configuration file `peimari-monitor.properties.example` is provided.

## Configuration

### Properties File
Create a `peimari-monitor.properties` file with the following settings:

```properties
# Directory to monitor for JSON files (required)
monitor.directory=c:\\Peimari

# Check interval in seconds (optional, default: 60)
monitor.interval.seconds=60

# API endpoint URL (required)
api.endpoint=https://pera.paimionrasti.fi/api/online

# API key for authentication (required)
api.key=your-api-key-here
```

See `peimari-monitor.properties.example` for a template.

### Command Line
The API key can also be provided as the first command line argument, which will override the properties file setting.

### Other Settings
To modify other settings (not externalized), edit the constants in `PeimariMonitor.java`:
- `MAX_READ_RETRIES`: Number of retry attempts for file read (default: 3)

## Building Native Image

The project includes a Maven profile for building a GraalVM native image:

```bash
mvn -Pnative clean package
```

This requires GraalVM with native-image installed. The resulting executable will be at `target/peimari-monitor` (or `target/peimari-monitor.exe` on Windows).

## GitHub Actions

The project includes a GitHub Actions workflow (`.github/workflows/build-native.yml`) that automatically builds a Windows native executable on every push. The native image is uploaded as an artifact and can be downloaded from the Actions tab.

To trigger a release build, create a git tag:

```bash
git tag v1.0.0
git push origin v1.0.0
```

The workflow will automatically create a GitHub release with the native executable attached.

## Deployment

### Native Image (Recommended)
Download the native executable from GitHub Actions artifacts. Create a `peimari-monitor.properties` file next to the executable:

```bash
cat > peimari-monitor.properties << EOF
monitor.directory=c:\\Peimari
api.endpoint=https://pera.paimionrasti.fi/api/online
api.key=your-api-key-here
EOF
peimari-monitor.exe
```

Or pass the API key as a command line argument (uses default directory and endpoint):

```bash
peimari-monitor.exe your-api-key-here
```

No Java runtime required!

### JAR File
For Windows deployment, copy the built JAR file to the target machine. Create an `APIKEY.txt` file or pass the key as argument:

```bash
echo "your-api-key-here" > APIKEY.txt
java -jar peimari-monitor-1.0.0.jar
```

Or with command line argument:

```bash
java -jar peimari-monitor-1.0.0.jar your-api-key-here
```

To run as a Windows service, consider using tools like:
- [NSSM (Non-Sucking Service Manager)](https://nssm.cc/)
- [WinSW (Windows Service Wrapper)](https://github.com/winsw/winsw)
