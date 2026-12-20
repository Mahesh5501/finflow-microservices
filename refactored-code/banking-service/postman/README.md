# Banking Service Postman

Import [banking-service.postman_collection.json](banking-service.postman_collection.json). It calls banking-service directly at `http://localhost:18085`.

Open an account only after the customer is KYC-approved in identity-service. Deposits and external transfers are simulated: the response says `simulated: true` and no real payment rail is called.

The shared environment is [FinFlow-Local.postman_environment.json](../../support/postman/FinFlow-Local.postman_environment.json). The full journey through the gateway is in [the Postman guide](../../support/postman/README.md).
