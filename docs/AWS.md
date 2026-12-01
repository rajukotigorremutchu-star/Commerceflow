# Deploying to AWS

**Nothing has been created on AWS.** Prices are AWS's published on-demand prices for US East (N. Virginia), looked up on
2026-11-30, for 730 hours a month, before tax. They can change, so check them before creating anything.

## Options

| Option | Monthly cost | What it shows |
|---|---|---|
| Run locally, share the repo and a recording | $0 | The code and the failure handling |
| **A. One Lightsail server (recommended)** | **about $12** | A live HTTPS demo, running the same Docker Compose setup |
| B. Managed services (Fargate, RDS, ElastiCache, load balancer) | about $76 or more | A typical production layout |

### A. One Lightsail server

Lightsail's 2 GB Linux plan is $0.01612 an hour (about $12 a month) with a public IPv4 address. Snapshots are $0.05 per
GB-month. Measured on a laptop while idle, the containers used about 415 MB together, so 2 GB leaves room. That is not a
load test. One server is a single point of failure, which is fine for a demo.

You also need a domain name pointing at the server, so Caddy can get an HTTPS certificate. Domain prices vary and are
not included.

### B. Managed services

| Part | Price | Per month |
|---|---|---|
| App on Fargate ARM, 0.5 vCPU and 1 GB | $0.03238 per vCPU-hour, $0.00356 per GB-hour | $14.42 |
| Web on Fargate ARM, 0.25 vCPU and 0.5 GB | same | $7.21 |
| RDS PostgreSQL db.t4g.micro, single zone | $0.016 an hour | $11.68 |
| RDS storage, 20 GB gp3 | $0.115 per GB-month | $2.30 |
| ElastiCache Valkey cache.t4g.micro | $0.0128 an hour | $9.34 |
| Application Load Balancer, before usage | $0.0225 an hour | $16.43 |
| Four public IPv4 addresses (two load balancer, two tasks) | $0.005 an hour each | $14.60 |
| **Total** | | **$75.98** |

Not included: load balancer usage, logs, backups, data transfer, image storage and secrets. This layout puts the tasks in
public subnets behind strict security groups, so it needs no NAT gateway. Run for one day, it costs about $2.50, if
everything is deleted afterwards. It also needs infrastructure code that does not exist yet, and the app has not been
tested on Valkey.

## Free tier

AWS says new accounts get $100 in credits and can earn up to $100 more, on a free plan that ends after 6 months or when
the credits run out. People who already have or had an AWS account are not eligible. AWS pages disagree on whether the
Lightsail free trial covers the $12 plan, so treat it as not free unless the console says otherwise.

## Plan for option A

Untested on AWS. Each step that costs money is marked.

1. In AWS Billing, create a budget alert at $5 and another at $15. Alerts do not stop spending.
2. **Costs money:** create a Lightsail instance (Ubuntu, 2 GB plan, public IPv4) and attach a static IP. A static IP
   that is not attached to an instance is also charged ($0.005 an hour, about $3.65 a month).
3. In its firewall, allow TCP 80 and 443 from anywhere, and 22 only from your own IP address.
4. Point your domain's A record at the static IP.
5. On the server, install Docker from Docker's own repository and add 2 GB of swap for the build.
6. Clone the repo and create `.env` with a long random `POSTGRES_PASSWORD` and `SITE_ADDRESS=your.domain`.
7. Start it:

   ```bash
   docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build --wait
   ```

8. Check that the site opens over HTTPS, and that ports 8080, 3000, 5432 and 6379 do not answer from outside.
9. Back up the database regularly to somewhere off the server:

   ```bash
   docker compose exec -T postgres pg_dump -U commerceflow commerceflow > backup.sql
   ```

### To stop all charges

Delete the instance, its snapshots and the static IP in the Lightsail console. Do not assume that stopping the instance
stops the charge. Check the bill the next day.

## What the production settings change

`docker-compose.prod.yml` was run on a laptop with `SITE_ADDRESS=localhost`:

- Only Caddy is published. The app, web, Postgres and Redis ports did not answer.
- HTTP redirected to HTTPS. A real certificate was not tested, because that needs a public domain.
- Health details were hidden.
- 120 rapid API requests from one client gave 44 answers and 76 "429 too many requests". Faking `X-Forwarded-For` did
  not get around it.

## Still open before real customers

There is no login, so an order is visible to anyone who knows its random id. Payments are simulated, so nothing here may
take real money. There are no automatic backups, alarms or second server.

## Sources

- AWS price list files for
  [Lightsail](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AmazonLightsail/current/us-east-1/index.json),
  [Fargate](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AmazonECS/current/us-east-1/index.json),
  [RDS](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AmazonRDS/current/us-east-1/index.json),
  [ElastiCache](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AmazonElastiCache/current/us-east-1/index.json),
  [load balancers](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AWSELB/current/us-east-1/index.json) and
  [IPv4](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AmazonVPC/current/us-east-1/index.json)
- [Lightsail bundles](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-bundles.html) and
  [pricing](https://aws.amazon.com/lightsail/pricing/)
- [AWS Free Tier FAQs](https://aws.amazon.com/free/free-tier-faqs/)
