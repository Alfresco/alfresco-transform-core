/*
 * #%L
 * Alfresco Transform Core
 * %%
 * Copyright (C) 2005 - 2022 Alfresco Software Limited
 * %%
 * This file is part of the Alfresco software.
 * -
 * If the software was purchased under a paid Alfresco license, the terms of
 * the paid license agreement will prevail.  Otherwise, the software is
 * provided under the following open source license terms:
 * -
 * Alfresco is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * -
 * Alfresco is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 * -
 * You should have received a copy of the GNU Lesser General Public License
 * along with Alfresco. If not, see <http://www.gnu.org/licenses/>.
 * #L%
 */
package org.alfresco.transform.tika.transformers;

import static org.alfresco.transform.base.util.ContentFailures.unreadableDocument;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_HTML;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_IMAGE_JPEG;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_IMAGE_PNG;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_IMAGE_TIFF;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_TEXT_CSV;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_TEXT_PLAIN;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_XHTML;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_XML;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UnsupportedEncodingException;
import java.io.Writer;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.sax.SAXTransformerFactory;
import javax.xml.transform.sax.TransformerHandler;
import javax.xml.transform.stream.StreamResult;

import com.google.common.collect.ImmutableList;
import org.apache.tika.config.loader.TikaJsonConfig;
import org.apache.tika.config.loader.TikaLoader;
import org.apache.tika.exception.TikaException;
import org.apache.tika.extractor.DocumentSelector;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.HttpHeaders;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.Zip;
import org.apache.tika.parser.EmptyParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.microsoft.OfficeParser;
import org.apache.tika.parser.microsoft.OfficeParserConfig;
import org.apache.tika.parser.microsoft.ooxml.OOXMLParser;
import org.apache.tika.parser.pdf.PDFParser;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.apache.tika.parser.pkg.PackageParser;
import org.apache.tika.sax.BodyContentHandler;
import org.apache.tika.sax.ExpandedTitleContentHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

import org.alfresco.transform.tika.parsers.TikaOfficeDetectParser;

@Component
@SuppressWarnings("PMD.GodClass") // Holds the parsers and options shared by all Tika transformers. Splitting it is a separate change.
public class Tika
{
    @SuppressWarnings("PMD.FieldNamingConventions") // `logger` is the convention throughout this codebase.
    private static final Logger logger = LoggerFactory.getLogger(Tika.class);

    private static final String TIKA_CONFIG = "tika-config.json";

    public static final String ARCHIVE = "Archive";
    public static final String OUTLOOK_MSG = "OutlookMsg";
    public static final String PDF_BOX = "PdfBox";
    public static final String OFFICE = "Office";
    public static final String POI = "Poi";
    public static final String OOXML = "OOXML";
    public static final String TIKA_AUTO = "TikaAuto";
    public static final String TEXT_MINING = "TextMining";

    public static final String TARGET_MIMETYPE = "--targetMimetype=";
    public static final String TARGET_ENCODING = "--targetEncoding=";
    public static final String INCLUDE_CONTENTS = "--includeContents";
    public static final String NOT_EXTRACT_BOOKMARKS_TEXT = "--notExtractBookmarksText";

    public static final String CSV = "csv";
    public static final String DOC = "doc";
    public static final String DOCX = "docx";
    public static final String HTML = "html";
    public static final String MSG = "msg";
    public static final String PDF = "pdf";
    public static final String PPTX = "pptx";
    public static final String TXT = "txt";
    public static final String XHTML = "xhtml";
    public static final String XLSX = "xlsx";
    public static final String XML = "xml";
    public static final String ZIP = "zip";

    public static final Parser packageParser = new PackageParser();
    public static final Parser pdfParser = new PDFParser();
    public static final Parser officeParser = new OfficeParser(officeParserConfig());
    public final Parser autoDetectParser;
    public static final Parser ooXmlParser = new OOXMLParser();
    public static final Parser tikaOfficeDetectParser = new TikaOfficeDetectParser();
    public final PDFParserConfig pdfParserConfig = new PDFParserConfig();

    /**
     * Tika 4 only writes the selected headers of an Outlook message (such as its Recipients) into the body if the OfficeParser is configured to. The configuration is given to {@link #officeParser}'s constructor and to the ParseContext of every transform.
     */
    private static OfficeParserConfig officeParserConfig()
    {
        OfficeParserConfig config = new OfficeParserConfig();
        config.setWriteSelectHeadersInBody(true);
        return config;
    }

    public static final DocumentSelector pdfBoxEmbededDocumentSelector = new DocumentSelector() {
        private final List<String> disabledMediaTypes = ImmutableList.of(MIMETYPE_IMAGE_JPEG,
                MIMETYPE_IMAGE_TIFF, MIMETYPE_IMAGE_PNG);

        @Override
        public boolean select(Metadata metadata)
        {
            String contentType = metadata.get(HttpHeaders.CONTENT_TYPE);
            if (contentType == null || contentType.equals("") || disabledMediaTypes == null)
            {
                return true;
            }
            return !disabledMediaTypes.contains(contentType);
        }
    };

    public Tika() throws TikaException, IOException, SAXException
    {
        TikaLoader tikaLoader = getTikaLoader();
        autoDetectParser = tikaLoader.loadAutoDetectParser();
    }

    public static TikaLoader getTikaLoader(Logger logger)
    {
        try
        {
            return getTikaLoader();
        }
        catch (Exception e)
        {
            logger.error("Failed to read " + TIKA_CONFIG, e);
            throw new IllegalStateException("Failed to read " + TIKA_CONFIG, e);
        }
    }

    private static TikaLoader getTikaLoader() throws TikaException, IOException, SAXException
    {
        ClassLoader classLoader = Tika.class.getClassLoader();
        try (InputStream config = classLoader.getResourceAsStream(TIKA_CONFIG))
        {
            if (config == null)
            {
                throw new IOException(TIKA_CONFIG + " not found on the classpath");
            }
            return TikaLoader.load(TikaJsonConfig.load(config), classLoader);
        }
    }

    // Extracts parameters form args
    void transform(Parser parser, DocumentSelector documentSelector, InputStream inputStream,
            OutputStream outputStream, String[] args)
    {
        String targetMimetype = null;
        String targetEncoding = null;
        Boolean includeContents = null;
        Boolean notExtractBookmarksText = null;

        for (String arg : args)
        {
            if (Objects.isNull(arg))
            {
                // ignore
            }
            else if (arg.startsWith(INCLUDE_CONTENTS))
            {
                getValue(arg, false, includeContents, INCLUDE_CONTENTS);
                includeContents = true;
            }
            else if (arg.startsWith(TARGET_ENCODING))
            {
                targetEncoding = getValue(arg, true, targetEncoding, TARGET_ENCODING);
            }
            else if (arg.startsWith(TARGET_MIMETYPE))
            {
                targetMimetype = getValue(arg, true, targetMimetype, TARGET_MIMETYPE);
            }
            else if (arg.startsWith(NOT_EXTRACT_BOOKMARKS_TEXT))
            {
                getValue(arg, false, notExtractBookmarksText, NOT_EXTRACT_BOOKMARKS_TEXT);
                notExtractBookmarksText = true;
            }
            else
            {
                throw new IllegalArgumentException("Unexpected argument " + arg);
            }
        }
        includeContents = includeContents == null ? false : includeContents;
        notExtractBookmarksText = notExtractBookmarksText == null ? false : notExtractBookmarksText;

        transform(parser, documentSelector, includeContents, notExtractBookmarksText, inputStream,
                outputStream, targetMimetype, targetEncoding);
    }

    private String getValue(String arg, boolean valueExpected, Object value, String optionName)
    {
        if (value != null)
        {
            throw new IllegalArgumentException("Duplicate " + optionName);
        }
        String stringValue = arg.substring(optionName.length()).trim();
        if (!valueExpected && stringValue.length() > 0)
        {
            throw new IllegalArgumentException("Unexpected value with " + optionName);
        }
        if (valueExpected && stringValue.length() == 0)
        {
            throw new IllegalArgumentException("Expected value with " + optionName);
        }
        return stringValue;
    }

    private void transform(Parser parser, DocumentSelector documentSelector,
            Boolean includeContents,
            Boolean notExtractBookmarksText,
            InputStream inputStream,
            OutputStream outputStream, String targetMimetype, String targetEncoding)
    {
        // Closing the TikaInputStream deletes any temporary file a parser spooled the source to
        try (Writer ow = new BufferedWriter(new OutputStreamWriter(outputStream, targetEncoding));
                TikaInputStream tikaInputStream = TikaInputStream.get(inputStream))
        {
            Metadata metadata = new Metadata();
            ParseContext context = buildParseContext(documentSelector, includeContents,
                    notExtractBookmarksText);
            ContentHandler handler = getContentHandler(targetMimetype, ow);

            parser.parse(tikaInputStream, handler, metadata, context);
            logSalvagedZip(metadata);
        }
        catch (UnsupportedEncodingException e)
        {
            throw new IllegalArgumentException("Unsupported encoding " + e.getMessage(), e);
        }
        catch (SAXException | TikaException e)
        {
            // The chosen parser rejected these bytes, unless a failed read lies underneath.
            throw unreadableDocument("The source could not be parsed: " + e.getMessage(), e);
        }
        catch (IOException e)
        {
            // Not classified here: could be the document, the output or the download; the classifier reads the message.
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /**
     * Tika 4 repairs ("salvages") a damaged zip based document, such as a truncated docx, and returns the text it could read, which may be partial or empty. The transform is a success, as agreed in the review of PR 1412. The repair is logged so a damaged source can still be traced.
     */
    private static void logSalvagedZip(Metadata metadata)
    {
        if (Boolean.TRUE.equals(metadata.getBoolean(Zip.SALVAGED)) && logger.isWarnEnabled())
        {
            logger.warn("The source is a damaged zip based document. Tika repaired it, so the text may be partial or empty.");
        }
    }

    private ContentHandler getContentHandler(String targetMimetype, Writer output)
    {
        try
        {
            if (MIMETYPE_TEXT_PLAIN.equals(targetMimetype))
            {
                return new BodyContentHandler(output);
            }
            if (MIMETYPE_TEXT_CSV.equals(targetMimetype))
            {
                return new CsvContentHandler(output);
            }

            SAXTransformerFactory factory = (SAXTransformerFactory) SAXTransformerFactory.newInstance();
            TransformerHandler transformerHandler = factory.newTransformerHandler();
            Transformer transformer = transformerHandler.getTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");

            if (MIMETYPE_HTML.equals(targetMimetype))
            {
                transformer.setOutputProperty(OutputKeys.VERSION, "1.1");
                transformer.setOutputProperty(OutputKeys.METHOD, HTML);
                transformerHandler.setResult(new StreamResult(output));
                return new ExpandedTitleContentHandler(transformerHandler);
            }
            else if (MIMETYPE_XHTML.equals(targetMimetype) || MIMETYPE_XML.equals(targetMimetype))
            {
                transformer.setOutputProperty(OutputKeys.METHOD, XML);
                transformerHandler.setResult(new StreamResult(output));
                return transformerHandler;
            }
            else
            {
                throw new IllegalArgumentException("Invalid target mimetype " + targetMimetype);
            }
        }
        catch (TransformerConfigurationException e)
        {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /**
     * A wrapper around the normal Tika BodyContentHandler for CSV rather encoding than tab separated.
     */
    protected static class CsvContentHandler extends BodyContentHandler
    {
        private static final char[] comma = new char[]{','};
        private static final Pattern all_nums = Pattern.compile("[\\d\\.\\-\\+]+");

        private boolean inCell = false;
        private boolean needsComma = false;

        protected CsvContentHandler(Writer output)
        {
            super(output);
        }

        @Override
        public void ignorableWhitespace(char[] ch, int start, int length)
                throws SAXException
        {
            if (length == 1 && ch[0] == '\t')
            {
                // Ignore tabs, as they mess up the CSV output
            }
            else
            {
                super.ignorableWhitespace(ch, start, length);
            }
        }

        @Override
        public void characters(char[] ch, int start, int length)
                throws SAXException
        {
            if (inCell)
            {
                StringBuffer t = new StringBuffer(new String(ch, start, length));

                // Quote if not all numbers
                if (all_nums.matcher(t).matches())
                {
                    super.characters(ch, start, length);
                }
                else
                {
                    for (int i = t.length() - 1; i >= 0; i--)
                    {
                        if (t.charAt(i) == '\"')
                        {
                            // Double up double quotes
                            t.insert(i, '\"');
                            i--;
                        }
                    }
                    t.insert(0, '\"');
                    t.append('\"');
                    char[] c = t.toString().toCharArray();
                    super.characters(c, 0, c.length);
                }
            }
            else
            {
                super.characters(ch, start, length);
            }
        }

        @Override
        public void startElement(String uri, String localName, String name,
                Attributes atts) throws SAXException
        {
            if (localName.equals("td"))
            {
                inCell = true;
                if (needsComma)
                {
                    super.characters(comma, 0, 1);
                    needsComma = true;
                }
            }
            else
            {
                super.startElement(uri, localName, name, atts);
            }
        }

        @Override
        public void endElement(String uri, String localName, String name)
                throws SAXException
        {
            if (localName.equals("td"))
            {
                needsComma = true;
                inCell = false;
            }
            else
            {
                if (localName.equals("tr"))
                {
                    needsComma = false;
                }
                super.endElement(uri, localName, name);
            }
        }
    }

    private ParseContext buildParseContext(DocumentSelector documentSelector,
            Boolean includeContents, Boolean notExtractBookmarksText)
    {
        ParseContext context = new ParseContext();

        // Also reaches the OfficeParser inside the auto detect parser, which reads embedded messages, such as those in an archive
        context.set(OfficeParserConfig.class, officeParserConfig());

        if (documentSelector != null)
        {
            context.set(DocumentSelector.class, documentSelector);
        }

        if (notExtractBookmarksText.equals(true))
        {
            pdfParserConfig.setExtractBookmarksText(false);
            // pdfParserConfig is set to override default settings
            context.set(PDFParserConfig.class, pdfParserConfig);
        }

        // If Archive transform
        if (includeContents != null)
        {
            context.set(Parser.class, includeContents ? autoDetectParser : new EmptyParser());
        }

        return context;
    }
}
