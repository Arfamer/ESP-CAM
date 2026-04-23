#include <ESP8266WiFi.h>
#include <ESP8266WebServer.h>

// TODO: Set your Wi-Fi credentials.
const char* WIFI_SSID = "TP-Link_A304";
const char* WIFI_PASS = "22525772";

// Android app calls: http://<ESP_IP>:80/blink?times=1|2|3
ESP8266WebServer server(80);

// On most ESP8266 boards LED_BUILTIN is active LOW.
void ledOn() {
  digitalWrite(LED_BUILTIN, LOW);
}

void ledOff() {
  digitalWrite(LED_BUILTIN, HIGH);
}

void blinkOnce() {
  ledOn();
  delay(150);
  ledOff();
  delay(120);
}

void blinkTimes(uint8_t times) {
  for (uint8_t i = 0; i < times; i++) {
    blinkOnce();
  }
}

void handleRoot() {
  String msg = "ESP8266 ready\n";
  msg += "IP: ";
  msg += WiFi.localIP().toString();
  msg += "\nUse GET /blink?times=1|2|3 to blink LED.\n";
  server.send(200, "text/plain; charset=utf-8", msg);
}

void handleBlink() {
  int times = 1;
  if (server.hasArg("times")) {
    times = server.arg("times").toInt();
  }

  if (times < 1 || times > 3) {
    server.send(400, "text/plain; charset=utf-8", "ERROR: times must be 1, 2 or 3");
    return;
  }

  blinkTimes((uint8_t)times);
  String response = "OK: blink_x";
  response += String(times);
  server.send(200, "text/plain; charset=utf-8", response);
}

void handleNotFound() {
  server.send(404, "text/plain; charset=utf-8", "Not found");
}

void connectWiFi() {
  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASS);

  Serial.println();
  Serial.println("=== ESP8266 BLINK SERVER ===");
  Serial.print("WiFi SSID: ");
  Serial.println(WIFI_SSID);
  Serial.print("Connecting");
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
  }
  Serial.println();
  Serial.print("Connected. ESP IP: ");
  Serial.println(WiFi.localIP());
  Serial.print("Blink URL: http://");
  Serial.print(WiFi.localIP());
  Serial.println("/blink?times=1");
void connectWiFi() {
  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASS);

  Serial.println();
  Serial.println("=== ESP8266 BLINK SERVER ===");
  Serial.print("WiFi SSID: ");
  Serial.println(WIFI_SSID);
  Serial.print("Connecting");
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
  }
  Serial.println();
  Serial.print("Connected. ESP IP: ");
  Serial.println(WiFi.localIP());
  Serial.print("Blink URL: http://");
  Serial.print(WiFi.localIP());
  Serial.println("/blink?times=1");
}

void setup() {
  Serial.begin(115200);
  delay(50);

  pinMode(LED_BUILTIN, OUTPUT);
  ledOff();

  connectWiFi();

  server.on("/", HTTP_GET, handleRoot);
  server.on("/blink", HTTP_GET, handleBlink);
  server.onNotFound(handleNotFound);
  server.begin();

  Serial.println("HTTP server started");
  Serial.println("Ready");
}

void loop() {
  server.handleClient();
}
