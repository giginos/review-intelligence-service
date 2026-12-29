ARGS ?= --help

.PHONY: run integration-test stop status logs

run:
	@sh ops/compose.sh run $(ARGS)

integration-test:
	@sh ops/compose.sh integration-test

stop:
	@sh ops/compose.sh stop

status:
	@sh ops/compose.sh status

logs:
	@sh ops/compose.sh logs
