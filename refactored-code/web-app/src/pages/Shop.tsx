import { FormEvent, useState } from "react";
import { useNavigate } from "react-router-dom";
import { api, money } from "../api";
import { Card, Field, Loading, useAction, useLoad } from "../ui";

type Product = { productId: number; name: string; unitPrice: number; availableQuantity: number; categoryName?: string; status: string };
type Cart = {
  cartId: number;
  subtotal: number;
  items: { productId: number; productName: string; unitPrice: number; quantity: number; lineTotal: number }[];
};

export default function Shop() {
  const navigate = useNavigate();
  const [q, setQ] = useState("");
  const [query, setQuery] = useState("");
  const products = useLoad(
    () => api<{ content: Product[] }>(`/api/v1/customer/products/search?size=50${query ? `&q=${encodeURIComponent(query)}` : ""}`),
    [query],
  );
  const cart = useLoad(() => api<Cart>("/api/v1/customer/carts").catch(() => undefined));
  const add = useAction();
  const checkout = useAction();

  const addToCart = (p: Product) =>
    add.run(async () => {
      await api("/api/v1/customer/carts/items", { body: { productId: p.productId, quantity: 1 } });
      await cart.reload();
    }, `Added ${p.name} to cart`);

  const [line1, setLine1] = useState("12 MG Road");
  const [city, setCity] = useState("Bengaluru");
  const [postalCode, setPostalCode] = useState("560001");
  const onCheckout = (e: FormEvent) => {
    e.preventDefault();
    checkout.run(async () => {
      await api("/api/v1/customer/carts/checkout", {
        idempotent: true,
        body: { shippingAddress: { line1, city, state: "KA", postalCode, country: "IN" } },
      });
      navigate("/orders");
    }, "Order placed");
  };

  return (
    <>
      <Card title="Catalogue">
        <form className="inline" onSubmit={(e) => { e.preventDefault(); setQuery(q.trim()); }}>
          <Field label="Search products" value={q} onChange={setQ} required={false} />
          <button>Search</button>
        </form>
        <Loading {...products} />
        {add.notice}
        <table>
          <thead>
            <tr><th>Product</th><th>Category</th><th>Price</th><th>In stock</th><th></th></tr>
          </thead>
          <tbody>
            {(products.data?.content ?? []).map((p) => (
              <tr key={p.productId}>
                <td>{p.name}</td>
                <td>{p.categoryName ?? "-"}</td>
                <td>{money(p.unitPrice)}</td>
                <td>{p.availableQuantity}</td>
                <td><button onClick={() => addToCart(p)} disabled={p.availableQuantity < 1}>Add to cart</button></td>
              </tr>
            ))}
          </tbody>
        </table>
        {products.data?.content.length === 0 && <p className="muted">No products found.</p>}
      </Card>
      <Card title="Cart">
        {!cart.data?.items.length ? (
          <p className="muted">Your cart is empty.</p>
        ) : (
          <>
            <table>
              <tbody>
                {cart.data.items.map((i) => (
                  <tr key={i.productId}>
                    <td>{i.productName}</td>
                    <td>× {i.quantity}</td>
                    <td>{money(i.lineTotal)}</td>
                    <td>
                      <button
                        className="secondary"
                        onClick={() => add.run(async () => { await api(`/api/v1/customer/carts/items/${i.productId}`, { method: "DELETE" }); await cart.reload(); }, "Removed")}
                      >
                        Remove
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            <p>Subtotal: <b data-testid="cart-subtotal">{money(cart.data.subtotal)}</b> · paid from your wallet at checkout</p>
            <form className="inline" onSubmit={onCheckout}>
              <Field label="Address" value={line1} onChange={setLine1} />
              <Field label="City" value={city} onChange={setCity} />
              <Field label="Postal code" value={postalCode} onChange={setPostalCode} />
              <button disabled={checkout.busy}>Checkout</button>
            </form>
          </>
        )}
        {checkout.notice}
      </Card>
    </>
  );
}
