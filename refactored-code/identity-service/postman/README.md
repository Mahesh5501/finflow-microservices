# Identity Service Postman

Import [identity-service.postman_collection.json](identity-service.postman_collection.json). It calls identity-service directly at `http://localhost:18081`.

Start with register, then verify the email, then log in. The verification token is in the API response when local token delivery is on, or in Mailpit at `http://localhost:8025`.

The shared environment is [FinFlow-Local.postman_environment.json](../../support/postman/FinFlow-Local.postman_environment.json). The full journey through the gateway is in [the Postman guide](../../support/postman/README.md).
