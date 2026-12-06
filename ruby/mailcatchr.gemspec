# frozen_string_literal: true

require_relative "lib/mailcatchr/version"

Gem::Specification.new do |spec|
  spec.name = "mailcatchr"
  spec.version = Mailcatchr::VERSION
  spec.authors = ["mailcatchr"]
  spec.email = ["support@mailcatchr.com"]
  spec.summary = "Client for the mailcatchr API: catchall test inboxes for automated email testing."
  spec.homepage = "https://docs.mailcatchr.com/"
  spec.license = "MIT"
  spec.required_ruby_version = ">= 3.0"
  spec.files = Dir["lib/**/*.rb", "README.md", "LICENSE"]
  spec.require_paths = ["lib"]
  spec.metadata["homepage_uri"] = spec.homepage
  spec.metadata["documentation_uri"] = "https://docs.mailcatchr.com/reference/sdks/"
  spec.metadata["source_code_uri"] = "https://github.com/mailcatchr/mailcatchr-sdk"
  spec.metadata["bug_tracker_uri"] = "https://github.com/mailcatchr/mailcatchr-sdk/issues"
end
