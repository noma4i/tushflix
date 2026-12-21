.PHONY: release release-publish site

site:
	bash scripts/site.sh

release:
	bash scripts/release.sh "$(VERSION)" --prepare

release-publish:
	bash scripts/release.sh "$(VERSION)" --publish
