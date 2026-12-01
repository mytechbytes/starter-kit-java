# Common tasks of the Java server, run in this folder, or from the top one with `make <task> BACKEND=java`. `make help`
# lists them.
-include .env
export

# The React application, which this server serves.
WEB = ../frontend

MVN = mvn --batch-mode --no-transfer-progress

# Messages go to the Mailpit container unless .env names a real server.
LOCAL = APP_ENV=development APP_ORIGIN='$(or $(APP_ORIGIN),http://localhost:5280)' HTTP_ADDR=127.0.0.1:$(API_PORT) \
	DATABASE_URL='postgres://$(POSTGRES_USER):$(POSTGRES_PASSWORD)@localhost:$(POSTGRES_PORT)/$(POSTGRES_DB)?sslmode=disable' \
	REDIS_URL='redis://:$(REDIS_PASSWORD)@localhost:$(REDIS_PORT)/0' \
	SMTP_HOST='$(or $(SMTP_HOST),localhost)' SMTP_PORT='$(or $(SMTP_PORT),$(SMTP_HOST_PORT),1225)' \
	SMTP_TLS='$(or $(SMTP_TLS),none)' MAIL_FROM="$${MAIL_FROM:-Starter Kit <no-reply@example.com>}" \
	SMS_PROVIDER="$${SMS_PROVIDER-mailpit}"

.PHONY: help env up down reset logs deps migrate seed api worker web push-key test check build hooks smoke \
	e2e e2e-two e2e-captcha

help: ## Show this list
	@grep -hE '^[a-z0-9-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-14s %s\n", $$1, $$2}'

env: ## Make .env with random passwords
	./scripts/init-env.sh

up: env ## Build and start everything in containers
	docker compose up --build --detach --wait

down: ## Stop the containers, keeping the data
	docker compose down

reset: ## Stop the containers and DELETE the local database, cache and uploaded files
	docker compose down --volumes

logs: ## Follow the logs
	docker compose logs --follow

deps: env ## Start only PostgreSQL, Redis and Mailpit, to run the code on this machine
	docker compose up --detach --wait postgres redis mailpit

migrate: ## Bring the local database up to date (needs deps)
	$(LOCAL) $(MVN) --quiet spring-boot:run -Dspring-boot.run.arguments=migrate

seed: ## Add the sample accounts to the local database
	$(LOCAL) $(MVN) --quiet spring-boot:run -Dspring-boot.run.arguments=seed

api: ## Run the server on this machine (needs deps and migrate)
	$(LOCAL) $(MVN) --quiet spring-boot:run

worker: ## Run the message worker on this machine
	$(LOCAL) $(MVN) --quiet spring-boot:run -Dspring-boot.run.arguments=worker

web: ## Run the web application on this machine, reloading as you edit
	cd $(WEB) && API_PROXY=http://localhost:$(API_PORT) npm run dev

push-key: ## Print a new key for browser notifications, to put in .env
	@$(MVN) --quiet spring-boot:run -Dspring-boot.run.arguments=push-key

test: ## Server tests, with throwaway PostgreSQL and Redis containers
	$(MVN) --quiet test

check: test ## Everything that is checked before a change is accepted

build: ## Package the program as target/starterkit.jar, after the tests
	$(MVN) package

hooks: ## Run the tests before each commit that changes the server
	git config core.hooksPath .githooks
	@echo "On: scripts/pre-commit runs before commits. 'git commit --no-verify' skips it once."

# The screens' browser tests get a stack of their own, with its own ports and data: their messages go to Mailpit
# whatever .env says, nothing reaches a real service, and the development database is not filled with test accounts.
# The stack is stopped afterwards and its data kept, its counts of sign-in attempts with it: a second run of every test
# within the hour is refused as too many attempts. Remove the stack in Docker first, or name another project and a
# network nothing else uses, such as: E2E_PROJECT=e2e-again E2E_NET=172.31.70 (E2E_TWO_NET, E2E_CAPTCHA_NET likewise).
# E2E_SPECS=billing, for one, runs only the files so named. Razorpay is played by the payment test itself.
E2E_SPECS ?=
E2E_PROJECT ?= starter-kit-java-e2e
E2E_NET ?= 172.31.60
E2E_CAPTCHA_NET ?= 172.31.61
E2E_TWO_NET ?= 172.31.62
E2E_PUSH_KEY := $(shell openssl rand -base64 32 2>/dev/null | tr '+/' '-_' | tr -d '=')
E2E_URL = http://localhost:5291
E2E_STACK = APP_ENV=development APP_ORIGIN=$(E2E_URL) WEB_PORT=5291 API_PORT=8391 METRICS_PORT=9491 \
	POSTGRES_PORT=5734 REDIS_PORT=6681 MAILPIT_PORT=8326 SMTP_HOST_PORT=1326 DOCKER_SUBNET=$(E2E_NET).0/24 \
	DOCKER_IP_RANGE=$(E2E_NET).128/25 DOCKER_WEB_ADDRESS=$(E2E_NET).10 ERROR_REPORTING_DSN= OTEL_EXPORTER_OTLP_ENDPOINT= \
	SMTP_HOST=mailpit SMTP_PORT=1025 SMTP_TLS=none SMTP_USERNAME= SMTP_PASSWORD= SMS_PROVIDER=mailpit \
	SMS_DEFAULT_COUNTRY=IN SMS_ALLOWED_COUNTRIES= GOOGLE_CLIENT_ID= GOOGLE_CLIENT_SECRET= MICROSOFT_CLIENT_ID= \
	MICROSOFT_CLIENT_SECRET= APPLE_CLIENT_ID= APPLE_TEAM_ID= APPLE_KEY_ID= APPLE_PRIVATE_KEY= STORAGE_DRIVER=local \
	S3_BUCKET= ENCRYPTION_OTHER_KEYS= WEB_PUSH_PRIVATE_KEY=$(E2E_PUSH_KEY) WEB_PUSH_SUBJECT=mailto:e2e@example.com \
	TURNSTILE_SITE_KEY= TURNSTILE_SECRET_KEY= TURNSTILE_VERIFY_URL= WEBHOOKS_ALLOW_PRIVATE=true \
	RAZORPAY_KEY_ID=rzp_test_stand_in RAZORPAY_KEY_SECRET=stand-in-secret RAZORPAY_WEBHOOK_SECRET=stand-in-hook-secret \
	RAZORPAY_API_URL=http://host.docker.internal:5599 RAZORPAY_RECURRING=true
E2E_COMPOSE = $(E2E_STACK) docker compose --project-name $(E2E_PROJECT)
# What the browser tests are told: where the stack is, and the sample accounts' password, read as they start.
E2E_RUN = SEED_PASSWORD="$${SEED_PASSWORD:-$$(sed -n 's/^SEED_PASSWORD=//p' "$(CURDIR)/.env")}" \
	E2E_BASE_URL=$(E2E_URL) E2E_MAILPIT_URL=http://localhost:8326

e2e: env ## Browser tests, on a stack of their own that is stopped afterwards (needs Docker and Google Chrome)
	$(E2E_COMPOSE) up --build --detach --wait
	cd $(WEB) && $(E2E_RUN) E2E_METRICS_URL=http://localhost:9491/metrics \
		npm run e2e -- $(E2E_SPECS); \
		status=$$?; cd "$(CURDIR)" && $(E2E_COMPOSE) stop; exit $$status

# With a CAPTCHA set up, checked by a stand-in on this machine. The widget is played by the test itself.
E2E_CAPTCHA_STACK = $(E2E_STACK) TURNSTILE_SITE_KEY=e2e-site-key TURNSTILE_SECRET_KEY=e2e-secret-key \
	TURNSTILE_VERIFY_URL=http://host.docker.internal:5598/verify DOCKER_SUBNET=$(E2E_CAPTCHA_NET).0/24 \
	DOCKER_IP_RANGE=$(E2E_CAPTCHA_NET).128/25 DOCKER_WEB_ADDRESS=$(E2E_CAPTCHA_NET).10
E2E_CAPTCHA_COMPOSE = $(E2E_CAPTCHA_STACK) docker compose --project-name $(E2E_PROJECT)-captcha

e2e-captcha: env ## Browser tests of the check that a person is asking
	$(E2E_CAPTCHA_COMPOSE) up --build --detach --wait
	cd $(WEB) && $(E2E_RUN) E2E_CAPTCHA=1 npm run e2e -- captcha.spec.ts; \
		status=$$?; cd "$(CURDIR)" && $(E2E_CAPTCHA_COMPOSE) stop; exit $$status

# The same tests against two servers that keep files in object storage.
E2E_TWO = $(E2E_STACK) METRICS_PORT_LAST=9492 API_PORT_LAST=8392 DOCKER_SUBNET=$(E2E_TWO_NET).0/24 \
	DOCKER_IP_RANGE=$(E2E_TWO_NET).128/25 DOCKER_WEB_ADDRESS=$(E2E_TWO_NET).10 docker compose --project-name $(E2E_PROJECT)-two \
	--file docker-compose.yml --file deploy/compose.two-instances.yml

e2e-two: env ## Browser tests with two server instances and object storage
	$(E2E_TWO) up --build --detach --wait
	cd $(WEB) && $(E2E_RUN) E2E_METRICS_URL=http://localhost:9491/metrics,http://localhost:9492/metrics \
		npm run e2e -- $(E2E_SPECS); \
		status=$$?; cd "$(CURDIR)" && $(E2E_TWO) stop; exit $$status

# The whole stack, built and thrown away, with ports of its own: a quick check that the containers fit together.
SMOKE_URL = http://localhost:5290
SMOKE_STACK = APP_ENV=development APP_ORIGIN=$(SMOKE_URL) WEB_PORT=5290 API_PORT=8390 METRICS_PORT=9490 \
	POSTGRES_PORT=5733 REDIS_PORT=6680 DOCKER_SUBNET=172.31.59.0/24 DOCKER_IP_RANGE=172.31.59.128/25 \
	DOCKER_WEB_ADDRESS=172.31.59.10 ERROR_REPORTING_DSN= OTEL_EXPORTER_OTLP_ENDPOINT= MAILPIT_PORT=8325 \
	SMTP_HOST_PORT=1325 SMTP_HOST=mailpit SMTP_PORT=1025 SMTP_TLS=none SMTP_USERNAME= SMTP_PASSWORD= \
	SMS_PROVIDER=mailpit SMS_DEFAULT_COUNTRY=IN GOOGLE_CLIENT_ID= MICROSOFT_CLIENT_ID= APPLE_CLIENT_ID= \
	STORAGE_DRIVER=local TURNSTILE_SITE_KEY= TURNSTILE_SECRET_KEY= WEB_PUSH_PRIVATE_KEY= WEBHOOKS_ALLOW_PRIVATE= \
	RAZORPAY_KEY_ID= RAZORPAY_KEY_SECRET= RAZORPAY_WEBHOOK_SECRET= RAZORPAY_API_URL= RAZORPAY_RECURRING=
SMOKE_COMPOSE = $(SMOKE_STACK) docker compose --project-name starter-kit-java-smoke

# The sample accounts' password is read from .env as the check runs: `env` may only just have added it, after make
# read the file.
smoke: env ## Start a temporary stack, ask it through the web server what it answers, and remove it
	$(SMOKE_COMPOSE) down --volumes >/dev/null 2>&1; $(SMOKE_COMPOSE) up --build --detach --wait
	SEED_PASSWORD="$${SEED_PASSWORD:-$$(sed -n 's/^SEED_PASSWORD=//p' .env)}" \
		./scripts/smoke.sh $(SMOKE_URL) http://localhost:8325; status=$$?; $(SMOKE_COMPOSE) down --volumes; exit $$status
