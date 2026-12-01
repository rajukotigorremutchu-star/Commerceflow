import { useEffect, useState } from 'react'
import { api, ApiError, paymentMethods, type Attempt, type Cart, type PaymentMethod, type Product } from './api'
import { money } from './App'
import { cartId, loadAttempt, saveAttempt } from './storage'

const MAX_QUANTITY = 99

export function Shop() {
  const [id] = useState(cartId)
  const [products, setProducts] = useState<Product[] | null>(null)
  const [cart, setCart] = useState<Cart | null>(null)
  const [method, setMethod] = useState<PaymentMethod>('SIMULATED_APPROVE')
  const [attempt, setAttempt] = useState<Attempt | null>(loadAttempt)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const loadProducts = () => api.products().then(setProducts)
  const loadCart = () => api.cart(id).then(setCart)

  useEffect(() => {
    // Loaded separately: products still show when only the cart store is down.
    loadProducts().catch(showError)
    loadCart().catch(showError)
  }, [])

  function showError(cause: unknown) {
    setError(cause instanceof Error ? cause.message : 'Something went wrong.')
  }

  async function change(action: () => Promise<Cart>) {
    setBusy(true)
    setError(null)
    try {
      setCart(await action())
    } catch (cause) {
      showError(cause)
    } finally {
      setBusy(false)
    }
  }

  const setQuantity = (productId: number, quantity: number) =>
    change(() => (quantity > 0 ? api.setQuantity(id, productId, quantity) : api.removeItem(id, productId)))

  function remember(next: Attempt | null) {
    saveAttempt(next)
    setAttempt(next)
  }

  async function checkout() {
    const current = attempt ?? { key: crypto.randomUUID(), method }
    remember(current) // saved before sending, so a lost answer can be retried safely
    setBusy(true)
    setError(null)
    try {
      const order = await api.checkout(id, current)
      remember(null)
      location.hash = `#/orders/${order.id}`
    } catch (cause) {
      showError(cause)
      // A 4xx is a definite "no". Anything else may have gone through, so keep the key for the retry.
      // 429 says nothing about an earlier try with this key, so it keeps the key too.
      if (cause instanceof ApiError && cause.status >= 400 && cause.status < 500 && cause.status !== 429) {
        remember(null)
        await Promise.allSettled([loadProducts(), loadCart()])
      }
    } finally {
      setBusy(false)
    }
  }

  const locked = busy || attempt !== null
  const inCart = (productId: number) => cart?.items.find((item) => item.productId === productId)?.quantity ?? 0

  return (
    <>
      {error && <p role="alert">{error}</p>}
      <div className="columns">
        <section aria-label="Products">
          <h1>Products</h1>
          {!products && !error && <p>Loading…</p>}
          {products?.map((p) => (
            <article key={p.id}>
              <div>
                <h2>{p.name}</h2>
                <p>{p.description}</p>
                <p className="muted">{p.available > 0 ? `${p.available} in stock` : 'Sold out'}</p>
              </div>
              <div className="buy">
                <strong>{money(p.priceCents)}</strong>
                <button
                  aria-label={`Add ${p.name} to cart`}
                  disabled={locked || !cart || p.available === 0 || inCart(p.id) >= MAX_QUANTITY}
                  onClick={() => setQuantity(p.id, inCart(p.id) + 1)}
                >
                  Add to cart
                </button>
              </div>
            </article>
          ))}
        </section>

        <aside aria-label="Cart">
          <h1>Cart</h1>
          {cart && cart.items.length === 0 && <p>Your cart is empty.</p>}
          {cart?.items.map((item) => (
            <div className="line" key={item.productId}>
              <span>
                {item.name}
                {item.quantity > item.available && <em> Only {item.available} in stock</em>}
              </span>
              <span className="stepper">
                <button aria-label={`One less ${item.name}`} disabled={locked} onClick={() => setQuantity(item.productId, item.quantity - 1)}>
                  −
                </button>
                {item.quantity}
                <button
                  aria-label={`One more ${item.name}`}
                  disabled={locked || item.quantity >= MAX_QUANTITY}
                  onClick={() => setQuantity(item.productId, item.quantity + 1)}
                >
                  +
                </button>
              </span>
              <span>{money(item.lineTotalCents)}</span>
            </div>
          ))}
          {cart?.unavailableProductIds.map((productId) => (
            <div className="line" key={productId}>
              <em>A product is no longer sold</em>
              <button disabled={locked} onClick={() => setQuantity(productId, 0)}>
                Remove
              </button>
            </div>
          ))}
          {cart && cart.items.length > 0 && (
            <p className="line total">
              <span>Total</span>
              <span>{money(cart.totalCents)}</span>
            </p>
          )}
          {attempt && !busy && <p>We don't know if your last checkout went through. Retrying will not charge you twice.</p>}
          {(attempt || (cart && cart.items.length > 0)) && (
            <>
              <label>
                Simulated payment result
                <select value={attempt?.method ?? method} disabled={locked} onChange={(e) => setMethod(e.target.value as PaymentMethod)}>
                  {Object.entries(paymentMethods).map(([value, label]) => (
                    <option key={value} value={value}>
                      {label}
                    </option>
                  ))}
                </select>
              </label>
              <button className="primary" disabled={busy || (!attempt && !!cart?.unavailableProductIds.length)} onClick={checkout}>
                {busy ? 'Working…' : attempt ? 'Retry checkout' : 'Check out'}
              </button>
            </>
          )}
        </aside>
      </div>
    </>
  )
}
