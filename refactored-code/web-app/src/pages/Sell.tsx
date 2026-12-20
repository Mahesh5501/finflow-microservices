import { FormEvent, useState } from "react";
import { api, can, currentSession, money, Page, refreshSession } from "../api";
import { Card, Field, Loading, Select, useAction, useLoad, when } from "../ui";
import type { Order } from "./Orders";

type Category = { categoryId?: number; id?: number; name: string };

export default function Sell() {
  const s = currentSession()!;
  const [shopName, setShopName] = useState("");
  const create = useAction();

  if (!can("commerce:merchant") || s.orgIds.length !== 1) {
    const onCreate = (e: FormEvent) => {
      e.preventDefault();
      create.run(async () => {
        await api("/api/v1/orgs", { body: { name: shopName } });
        // The merchant permission is issued in the next token.
        await refreshSession();
      }, "Shop created");
    };
    return (
      <Card title="Start selling">
        <p className="muted">Create a shop (an organisation). You become its admin and can list products.</p>
        <form onSubmit={onCreate}>
          <Field label="Shop name" value={shopName} onChange={setShopName} />
          <button disabled={create.busy}>Create shop</button>
        </form>
        {create.notice}
      </Card>
    );
  }
  return <Merchant />;
}

function Merchant() {
  const categories = useLoad(() => api<Category[]>("/api/v1/customer/categories"));
  const orders = useLoad(() => api<Page<Order>>("/api/v1/merchant/orders?limit=50"));

  const [catName, setCatName] = useState("Electronics");
  const cat = useAction();
  const onCategory = (e: FormEvent) => {
    e.preventDefault();
    cat.run(async () => {
      const slug = `${catName.toLowerCase().replace(/[^a-z0-9]+/g, "-")}-${Date.now().toString(36)}`;
      await api("/api/v1/merchant/categories", { body: { name: catName, slug } });
      await categories.reload();
    }, "Category created");
  };

  const [name, setName] = useState("");
  const [price, setPrice] = useState("499.00");
  const [qty, setQty] = useState("10");
  const [categoryId, setCategoryId] = useState("");
  const product = useAction();
  const onProduct = (e: FormEvent) => {
    e.preventDefault();
    product.run(async () => {
      await api("/api/v1/merchant/products", {
        body: { name, unitPrice: price, availableQuantity: Number(qty), categoryId: categoryId ? Number(categoryId) : undefined },
      });
    }, "Product listed");
  };

  const ship = useAction();
  const fulfil = (o: Order, step: "start" | "complete") =>
    ship.run(async () => {
      await api(`/api/v1/merchant/orders/${o.orderId}/fulfilment/${step}`, {
        body: step === "start" ? { carrier: "BlueDart", trackingNumber: `BD${Date.now()}` } : undefined,
        method: "POST",
      });
      await orders.reload();
    }, step === "start" ? `Order ${o.orderNumber} shipped` : `Order ${o.orderNumber} delivered`);

  const catOptions = (categories.data ?? []).map((c) => [String(c.categoryId ?? c.id), c.name] as [string, string]);

  return (
    <>
      <div className="grid">
        <Card title="Add category">
          <form onSubmit={onCategory}>
            <Field label="Category name" value={catName} onChange={setCatName} />
            <button disabled={cat.busy}>Add category</button>
          </form>
          {cat.notice}
        </Card>
        <Card title="List a product">
          <form onSubmit={onProduct}>
            <Field label="Product name" value={name} onChange={setName} />
            <Field label="Unit price" value={price} onChange={setPrice} />
            <Field label="Quantity" value={qty} onChange={setQty} />
            <Select label="Category" value={categoryId} onChange={setCategoryId} options={[["", "None"], ...catOptions]} />
            <button disabled={product.busy}>List product</button>
          </form>
          {product.notice}
        </Card>
      </div>
      <Card title="Orders to fulfil" actions={<button className="secondary" onClick={orders.reload}>Reload</button>}>
        <Loading {...orders} />
        {ship.notice}
        <table>
          <thead>
            <tr><th>Order</th><th>Placed</th><th>Total</th><th>Status</th><th>Tracking</th><th></th></tr>
          </thead>
          <tbody>
            {(orders.data?.items ?? []).map((o) => (
              <tr key={o.orderId} data-testid="merchant-order-row">
                <td>{o.orderNumber}</td>
                <td>{when(o.createdAt)}</td>
                <td>{money(o.totalAmount, o.currencyCode)}</td>
                <td><span className="badge">{o.status}</span></td>
                <td>{o.trackingNumber ?? "-"}</td>
                <td className="row">
                  {o.status === "CONFIRMED" && <button onClick={() => fulfil(o, "start")}>Ship</button>}
                  {o.status === "FULFILMENT_PENDING" && <button onClick={() => fulfil(o, "complete")}>Mark delivered</button>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </>
  );
}
