# Notification Service Postman

Import [notification-service.postman_collection.json](notification-service.postman_collection.json). It calls notification-service directly at `http://localhost:18084`.

List the inbox and notification preferences with a customer access token. New messages appear after other services publish Kafka events, so an empty inbox is normal until those services have run.

The shared environment is [FinFlow-Local.postman_environment.json](../../support/postman/FinFlow-Local.postman_environment.json). The full journey through the gateway is in [the Postman guide](../../support/postman/README.md).
