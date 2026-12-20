# Credit Service Postman

Import [credit-service.postman_collection.json](credit-service.postman_collection.json). It calls credit-service directly at `http://localhost:18086`.

Use it for card applications, cards, bills, disputes, and loans. Card and loan money is posted by banking-service, so disbursement and repayment also need banking-service and Kafka. The bureau and the card network are simulated. Do not send real card data.

The shared environment is [FinFlow-Local.postman_environment.json](../../support/postman/FinFlow-Local.postman_environment.json). The full journey through the gateway is in [the Postman guide](../../support/postman/README.md).
