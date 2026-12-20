# Wallet Postman

Import [wallet-service.postman_collection.json](wallet-service.postman_collection.json), set the customer token, and create or open a test wallet. The collection captures its `walletId`. Use a second same-currency wallet for P2P and a staff token for freeze and unfreeze.

The bank-transfer folder uses an owned account from banking-service. Start Kafka and poll the transfer status after load or unload. The payment folder uses a funded wallet, test merchant organisation, and order reference. Keep the same order reference through capture, lookup and refund.

[FinFlow Postman guide](../../support/postman/README.md)
