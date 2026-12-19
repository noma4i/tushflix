.PHONY: release release-publish

release:
	bash scripts/release.sh "$(VERSION)" --prepare

release-publish:
	bash scripts/release.sh "$(VERSION)" --publish
