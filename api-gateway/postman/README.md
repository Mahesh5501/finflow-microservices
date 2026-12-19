# API Gateway Postman

Import [api-gateway.postman_collection.json](api-gateway.postman_collection.json). The collection uses `http://localhost:18080` by default.

- **Health** checks Actuator.
- **Edge** checks liveness, readiness, fallback response, CORS and authentication.
- **Routed requests** exercise identity, wallet, commerce, notification, banking, and credit through the gateway. Start the target service first. The wallet lookup needs a wallet owned by the customer in `userId`.

[FinFlow Postman guide](../../support/postman/README.md)
