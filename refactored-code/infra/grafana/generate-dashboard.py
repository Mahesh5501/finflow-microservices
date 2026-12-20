import json
import sys

DS = {"type": "prometheus", "uid": "finflow-prometheus"}

panels_spec = [
    ("Services up", "stat", 'up{job="finflow-services"}', "{{service}}", None),
    ("Request rate (req/s)", "timeseries", "sum by (service) (rate(http_server_requests_seconds_count[1m]))", "{{service}}", "reqps"),
    ("5xx error ratio", "timeseries",
     'sum by (service) (rate(http_server_requests_seconds_count{status=~"5.."}[5m])) / sum by (service) (rate(http_server_requests_seconds_count[5m]))',
     "{{service}}", "percentunit"),
    ("p95 latency", "timeseries",
     "histogram_quantile(0.95, sum by (service, le) (rate(http_server_requests_seconds_bucket[5m])))", "{{service}}", "s"),
    ("4xx by service", "timeseries",
     'sum by (service) (rate(http_server_requests_seconds_count{status=~"4.."}[5m]))', "{{service}}", "reqps"),
    ("Kafka consumer records/s", "timeseries",
     "sum by (service) (rate(spring_kafka_listener_seconds_count[1m]))", "{{service}}", "ops"),
    ("Kafka producer sends/s", "timeseries",
     "sum by (service) (rate(spring_kafka_template_seconds_count[1m]))", "{{service}}", "ops"),
    ("Circuit breaker state (gateway)", "timeseries",
     "resilience4j_circuitbreaker_state", "{{name}} {{state}}", None),
    ("Gateway route latency p95", "timeseries",
     "histogram_quantile(0.95, sum by (routeId, le) (rate(spring_cloud_gateway_requests_seconds_bucket[5m])))", "{{routeId}}", "s"),
    ("JVM heap used", "timeseries", 'sum by (service) (jvm_memory_used_bytes{area="heap"})', "{{service}}", "bytes"),
    ("Hikari active connections", "timeseries", "sum by (service) (hikaricp_connections_active)", "{{service}}", None),
    ("Hikari pending threads", "timeseries", "sum by (service) (hikaricp_connections_pending)", "{{service}}", None),
]

panels = []
for i, (title, kind, expr, legend, unit) in enumerate(panels_spec):
    width = 24 if kind == "stat" else 12
    y = 0 if i == 0 else 4 + ((i - 1) // 2) * 8
    x = 0 if (i == 0 or (i - 1) % 2 == 0) else 12
    panel = {
        "id": i + 1,
        "title": title,
        "type": kind,
        "datasource": DS,
        "gridPos": {"h": 4 if kind == "stat" else 8, "w": width, "x": x, "y": y},
        "targets": [{"refId": "A", "datasource": DS, "expr": expr, "legendFormat": legend}],
        "fieldConfig": {"defaults": {"unit": unit} if unit else {}, "overrides": []},
        "options": {},
    }
    panels.append(panel)

dashboard = {
    "uid": "finflow-overview",
    "title": "FinFlow Platform Overview",
    "tags": ["finflow"],
    "timezone": "browser",
    "schemaVersion": 39,
    "version": 1,
    "refresh": "10s",
    "time": {"from": "now-30m", "to": "now"},
    "panels": panels,
}

with open(sys.argv[1], "w", encoding="utf-8") as f:
    json.dump(dashboard, f, indent=2)
