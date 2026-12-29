# Tika 4 in the Tika T-Engine

The Tika T-Engine (`engines/tika`, also bundled in `engines/aio`) uses **Apache Tika 4.3.0**.
It used Tika 3.4.0 before. Tika 4.3.0 needs **Apache POI 6.0.0**, so `dependency.poi.version`
is 6.0.0 too. Java 17 is still the minimum.

Jira: ACS-13778 (implementation), ACS-13570 (PoC analysis).

## Configuration moved from XML to JSON

Tika 4 no longer reads XML configuration, so the engine now reads a JSON file in place of each
XML file.

| Deprecated, not read | Read now | Loaded by |
| --- | --- | --- |
| `tika-config.xml` | `tika-config.json` | `Tika.getTikaLoader`, with Tika's `TikaLoader` |
| `parsers/external/config/exiftool-parser.xml` | `parsers/external/config/exiftool-config.json` | `ExifToolParser` |

The XML files are still in the jar, each with a comment that marks it as deprecated. The engine
does not load them, and they will be removed in a future release. Do not change them: edit the
JSON files.

`tika-config.json` lists the same parsers in the same order as `tika-config.xml`, plus one
`office-parser` entry.

```json
{
  "parsers": [
    { "package-parser": { "_mime-include": ["application/vnd.apple.keynote.13"] } },
    { "office-parser": { "writeSelectHeadersInBody": true } },
    { "default-parser": { "exclude": ["office-parser"] } }
  ]
}
```

The `office-parser` entry makes Outlook messages read through the default parsers, such as a
`.msg` inside an archive, keep their From, To, Cc and Recipients block. It is excluded from the
default parser so it is not loaded twice. It does not change which parser reads any type:
`TikaConfigTest` compares every type with the same config without the entry.

The ATS-816 package parser entry has no effect, and it had none with Tika 3.x either. When
several parsers claim a type, the one listed last wins. The default parser comes last and
includes `IWork13PackageParser`, so that parser reads `application/vnd.apple.keynote.13`. This
was checked against Tika 3.3.3 with the old XML file, and `TikaConfigTest` checks it for Tika 4.
The entry is kept so the config matches the old one. Removing it is a separate decision.

Tika 4.3.0 is built against newer commons-codec (1.23.0) and commons-lang3 (3.22.0) than the
Spring Boot BOM manages, so the root `pom.xml` overrides those two versions.

The old `<service-loader initializableProblemHandler="ignore"/>` setting has no JSON
equivalent. Tika may log a warning at start-up for an optional library that is not present.

### ExifTool

`exiftool-config.json` is a Tika `external-parser` definition. It holds the command, the
install check, the supported image types and the output limits. Tika's output handler can only
store values under keys named in its `captureMap`, so `ExifToolParser` fills the `captureMap`
when it is created:

* by default, with the keys of `IPTCMetadataExtractor_metadata_extract.properties`
* for a request that sends its own extract mapping, with the keys of that mapping

An ExifTool tag that is not in the mapping is no longer captured. The Tika 3 parser captured
every tag ExifTool printed, but only mapped tags ever reached the repository.

The `transform.core.tika.exifTool.windowsOS` and `transform.core.tika.exifTool.unixOS`
properties still override the command. `${INPUT}` is converted to Tika's `${INPUT_FILE}`, and
any argument with `${OUTPUT}`, such as `FOO=${OUTPUT}`, is dropped, as Tika 4 does not need it.
A leading `env` is dropped with it, unless it still sets another variable or has an option, as in
`env LANG=C FOO=${OUTPUT} exiftool ...`. The `-sep` value is read from the command, wherever it
appears.

If ExifTool is not installed, the engine logs an error and IPTC extraction falls back to Tika's
own image parsers, as before. This only works because the image types are listed under
`supportedTypes`, which Tika reports only when the install check passes. Do not list them under
`_mime-include`: Tika then reports the types without running the check, and extraction fails
when it tries to run the missing ExifTool.

`IPTCMetadataExtractor` keeps the parser for the default mapping. It also keeps the parsers for
the 16 most recently used request mappings, as a client can send a mapping with any tags.

### Migration note for custom XML configuration

If you supplied your own `tika-config.xml` or `exiftool-parser.xml`, for example by mounting
it over the file in the image or putting it first on the classpath, it is now ignored, like the
deprecated copy in the jar. Convert it to JSON:

* For `tika-config.xml`, use the converter in tika-app:
  `java -jar tika-app-4.3.0.jar --convert-config-xml-to-json=tika-config.xml`.
  It only converts the `parsers` section. Parser class names become short names, for example
  `org.apache.tika.parser.pkg.PackageParser` becomes `package-parser`.
  The converter drops `<mime>` elements without a warning. Run on the old Alfresco
  `tika-config.xml`, it writes `"package-parser": {}` and loses the
  `application/vnd.apple.keynote.13` restriction. Add each `<mime>` value back by hand as
  `"_mime-include": [...]` under its parser, and compare the result with your XML.
  Then add the `office-parser` entry and its `exclude` from `tika-config.json`, or messages
  inside archives lose their headers.
* For `exiftool-parser.xml`, copy `exiftool-config.json` and change `commandLine`,
  `supportedTypes` or the limits. Add the tags to capture to your
  `IPTCMetadataExtractor_metadata_extract.properties` mapping, not to the JSON.

See the Tika [migration guide](https://tika.apache.org/docs/4.2.x/migration-to-4x/migrating-to-4x.html)
and the [external parser configuration](https://tika.apache.org/docs/4.2.x/configuration/parsers/external-parser.html).

## Behaviour changes

| Area | Tika 3 | Tika 4.3.0 |
| --- | --- | --- |
| Damaged docx, xlsx, pptx | A file cut in half was read, with whatever text survived (since Tika 3.3). Heavier damage failed with 422. | Tika repairs ("salvages") the zip and the transform succeeds, with partial, empty or meaningless text. See [Damaged docx, xlsx and pptx](#damaged-docx-xlsx-and-pptx). |
| OOXML part over an XML parser limit | Partial text was returned. | Fails with `XMLParserLimitException` (TIKA-5092). It is classified as 422. |
| `cm:author` of an image with several XMP creators | All creators, for example `John Smith, Jane Doe`. | Unchanged. Tika 4 only leaves the first creator in `dc:creator`, so the engine reads the full list from `xmp:dc:creator`. |
| `cm:created` of an image with both EXIF and XMP dates | The EXIF date, for example `2013-08-01T16:24:50`. | The XMP create date in UTC, for example `2012-06-22T16:30:05Z`. Tika 4 reads XMP first and has no setting to change this. |
| Outlook `.msg` text | The From, To, Cc and Recipients block was written before the body. | Unchanged, also for a message inside an archive transformed with `includeContents`. `writeSelectHeadersInBody` is set on the Office parser that the engine creates and on the `office-parser` entry in `tika-config.json`. There are more blank lines between the headers and the body. |
| Tika housekeeping metadata | Copied as raw metadata. | Keys that start with `tk:` or `X-TIKA:` are skipped. Tika 4 does not allow them to be read as properties, and they are not document metadata. |

### Damaged docx, xlsx and pptx

When a zip's central directory is missing or broken, Tika 4 reads the entries it can find and flags
the document with `zip:salvaged`. The engine treats a salvaged document as a successful transform
and logs a warning. This was agreed in the review of
[PR 1412](https://github.com/Alfresco/alfresco-transform-core/pull/1412), which also asked that the
damaged-file tests stay, changed to prove that the files are salvaged.

Results for the `quick.*` test files:

| Damage | Tika 3 | Tika 4.3.0 | Text from Tika 4.3.0 |
| --- | --- | --- | --- |
| Cut in half | Transformed | Transformed, salvaged | docx, pptx: all of it. xlsx: none. |
| Only the first 5% left | 422 | docx, xlsx: transformed, salvaged. pptx: 422, as the part Tika needs is gone. | docx, xlsx: none. |
| Bytes after 600 overwritten | 422 | Transformed, salvaged | `[Content_Types].xml`, the name of a zip entry, not document text. |

The Tika 3 column was measured with 3.3.3. Its 422 results are the ones the master branch's tests
assert for 3.4.0.

A salvaged document can be indexed with little or misleading text, such as the entry name above.
The warning in the engine log is the only sign that the source was damaged.

Damaged doc, odt and pdf files still fail with 422.

`TikaFailureClassificationTest` checks that every file in the table that Tika 4 transforms is
salvaged and flagged, and `ClassifierLibraryPinningTest` checks the 5% docx and xlsx. A Tika change
that stops salvaging them fails the build. In alfresco-transform-service, `DamagedSourceIT` checks
that the router passes a salvaged result on as a success.

### Mimetype detection

The engine is selected by the mimetype ACS sends, so these differences only affect Tika's own
detection inside the engine. No engine configuration was changed.

* `.bmp` is detected as `image/bmp; format=compressed`.
* `.md` is detected as `text/markdown`, not `text/x-web-markdown`.
* Raw camera files are detected with specific types, such as `image/x-raw-sony` for `.ARW`.
* JSON is detected from its content as `application/json` (TIKA-5067), even without a `.json`
  name, and Tika's new JSON parser extracts it as "key: value" lines.

The JSON change reaches the extracted text. The `TikaAuto` transform detects the type itself, so
JSON sent as `text/plain` is extracted as, for example, `name: quick brown fox` rather than as the
raw JSON. Every key and value is still in the text, so it can still be indexed.
