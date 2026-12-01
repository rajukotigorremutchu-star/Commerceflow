package com.commerceflow.checkoutservice.cart;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** Each cart is one Redis hash: product id -> quantity. */
@Component
class CartStore {

	/** Runs as one atomic step, so a crash can never leave a cart without an expiry. */
	private static final RedisScript<Long> PUT = new DefaultRedisScript<>("""
			redis.call('HSET', KEYS[1], ARGV[1], ARGV[2])
			return redis.call('PEXPIRE', KEYS[1], ARGV[3])
			""", Long.class);

	private static final RedisScript<Long> REMOVE = new DefaultRedisScript<>("""
			redis.call('HDEL', KEYS[1], ARGV[1])
			return redis.call('PEXPIRE', KEYS[1], ARGV[2])
			""", Long.class);

	/** Takes bought quantities out of the cart, once per order even if called again. */
	private static final RedisScript<Long> REMOVE_PURCHASED = new DefaultRedisScript<>("""
			if not redis.call('SET', KEYS[2], '1', 'NX', 'PX', ARGV[1]) then
			  return 0
			end
			for i = 2, #ARGV, 2 do
			  local left = tonumber(redis.call('HGET', KEYS[1], ARGV[i]) or '0') - tonumber(ARGV[i + 1])
			  if left > 0 then
			    redis.call('HSET', KEYS[1], ARGV[i], left)
			  else
			    redis.call('HDEL', KEYS[1], ARGV[i])
			  end
			end
			return 1
			""", Long.class);

	private final StringRedisTemplate redis;

	private final Duration ttl;

	CartStore(StringRedisTemplate redis, @Value("${commerceflow.cart.ttl}") Duration ttl) {
		this.redis = redis;
		this.ttl = ttl;
	}

	/** Quantities by product id; empty if the cart is new or has expired. */
	Map<Long, Integer> find(UUID cartId) {
		HashOperations<String, String, String> hashes = redis.opsForHash();
		Map<Long, Integer> quantities = new TreeMap<>();
		hashes.entries(key(cartId)).forEach((id, qty) -> quantities.put(Long.valueOf(id), Integer.valueOf(qty)));
		return quantities;
	}

	void put(UUID cartId, long productId, int quantity) {
		redis.execute(PUT, List.of(key(cartId)), Long.toString(productId), Integer.toString(quantity), ttlMillis());
	}

	void remove(UUID cartId, long productId) {
		redis.execute(REMOVE, List.of(key(cartId)), Long.toString(productId), ttlMillis());
	}

	void removePurchased(UUID cartId, UUID orderId, Map<Long, Integer> bought) {
		List<String> args = new ArrayList<>(List.of(ttlMillis()));
		bought.forEach((id, quantity) -> {
			args.add(id.toString());
			args.add(quantity.toString());
		});
		redis.execute(REMOVE_PURCHASED, List.of(key(cartId), "cart-purchased:" + orderId), args.toArray());
	}

	private String ttlMillis() {
		return Long.toString(ttl.toMillis());
	}

	private static String key(UUID cartId) {
		return "cart:" + cartId;
	}

}
