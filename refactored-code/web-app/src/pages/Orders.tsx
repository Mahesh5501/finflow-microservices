import { api, money, Page } from "../api";
import { Card, Loading, useAction, useLoad, when } from "../ui";

export type Order = {
  orderId: number;
  orderNumber: string;
  status: string;
  totalAmount: number;
  discountAmount?: number;
  currencyCode: string;
  createdAt: string;
  carrier?: string;
  trackingNumber?: string;
  items?: { productName: string; quantity: number }[];
};

export default function Orders() {
  const orders = useLoad(() => api<Page<Order>>("/api/v1/customer/orders?limit=50"));
  const { run, notice } = useAction();

  const act = (o: Order, action: "pay" | "cancel") =>
    run(async () => {
      await api(`/api/v1/customer/orders/${o.orderId}/${action}`, { method: "POST", idempotent: true });
      await orders.reload();
    }, action === "pay" ? "Payment submitted" : "Order cancelled");

  return (
    <Card title="My orders" actions={<button className="secondary" onClick={orders.reload}>Reload</button>}>
      <Loading {...orders} />
      {notice}
      {orders.data?.items.length === 0 && <p className="muted">No orders yet.</p>}
      <table>
        <thead>
          <tr><th>Order</th><th>Placed</th><th>Items</th><th>Total</th><th>Status</th><th>Shipment</th><th></th></tr>
        </thead>
        <tbody>
          {(orders.data?.items ?? []).map((o) => (
            <tr key={o.orderId} data-testid="order-row">
              <td>{o.orderNumber}</td>
              <td>{when(o.createdAt)}</td>
              <td>{o.items?.map((i) => `${i.productName} × ${i.quantity}`).join(", ")}</td>
              <td>{money(o.totalAmount, o.currencyCode)}</td>
              <td><span className="badge" data-testid="order-status">{o.status}</span></td>
              <td data-testid="order-tracking">{o.trackingNumber ? `${o.carrier ?? ""} ${o.trackingNumber}` : "-"}</td>
              <td className="row">
                {["CREATED", "PENDING_PAYMENT"].includes(o.status) && <button onClick={() => act(o, "pay")}>Pay now</button>}
                {["CREATED", "PENDING_PAYMENT", "ACTION_REQUIRED", "PAYMENT_FAILED", "CONFIRMED"].includes(o.status) && (
                  <button className="secondary" onClick={() => act(o, "cancel")}>Cancel</button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}
