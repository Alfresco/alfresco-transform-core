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
package org.alfresco.transform.tika.parsers;

import static org.alfresco.transform.common.Mimetype.MIMETYPE_IMAGE_JPEG;
import static org.alfresco.transform.common.Mimetype.MIMETYPE_IMAGE_TIFF;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.tika.config.loader.TikaJsonConfig;
import org.apache.tika.config.loader.TikaLoader;
import org.apache.tika.exception.TikaException;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.HttpHeaders;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MediaType;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.image.ImageParser;
import org.apache.tika.parser.image.JpegParser;
import org.apache.tika.parser.image.TiffParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

import org.alfresco.transform.base.executors.RuntimeExec;

/**
 * Extracts image metadata with ExifTool, then adds what Tika's own image parsers find.
 * <p>
 * ExifTool runs through Tika's {@code external-parser}, configured in {@code exiftool-config.json}. Tika's output handler can only store a value under a key named in its configuration, so the ExifTool tags to capture are added to the {@code captureMap} when this parser is created.
 */
public class ExifToolParser implements Parser
{
    private static final long serialVersionUID = 1L;

    private static final Logger logger = LoggerFactory.getLogger(ExifToolParser.class);

    private static final String EXIFTOOL_CONFIG = "parsers/external/config/exiftool-config.json";
    private static final String EXTERNAL_PARSER_POINTER = "/parsers/0/external-parser";
    private static final String CAPTURE_MAP_POINTER = "/stdoutHandler/regex-capture-parser/captureMap";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    // The tokens used by the transform.core.tika.exifTool.* commands and the ones used by Tika's external-parser
    private static final String COMMAND_INPUT_TOKEN = "${INPUT}";
    private static final String COMMAND_OUTPUT_TOKEN = "${OUTPUT}";
    private static final String TIKA_INPUT_TOKEN = "${INPUT_FILE}";

    protected static final String DEFAULT_SEPARATOR = ", ";
    protected static final String SEPARATOR_SETTING = "-sep";

    private final Parser exifTool;
    private String separator;

    public ExifToolParser()
    {
        this(null, Collections.emptySet());
    }

    /**
     * @param exifRuntimeExec
     *            if not {@code null} and it has a command, this is used as the ExifTool command instead of the one in {@code exiftool-config.json}.
     * @param metadataKeys
     *            the ExifTool tags (as printed with {@code -G1}, for example {@code XMP-dc:Creator}) whose values are captured. Normally the keys of the metadata extract mapping.
     */
    public ExifToolParser(RuntimeExec exifRuntimeExec, Collection<String> metadataKeys)
    {
        this(exifRuntimeExec, metadataKeys, externalParser -> {});
    }

    /**
     * For tests: {@code customiser} may change the external-parser definition read from {@code exiftool-config.json} before Tika loads it.
     */
    @SuppressWarnings("PMD.InvalidLogMessageFormat") // SLF4J logs the trailing exception with its stack trace; PMD does not see the multi-catch variable as one.
    ExifToolParser(RuntimeExec exifRuntimeExec, Collection<String> metadataKeys, Consumer<ObjectNode> customiser)
    {
        Parser parser = null;
        ClassLoader classLoader = ExifToolParser.class.getClassLoader();
        try (InputStream config = classLoader.getResourceAsStream(EXIFTOOL_CONFIG))
        {
            if (config == null)
            {
                throw new IOException(EXIFTOOL_CONFIG + " not found on the classpath");
            }
            JsonNode root = OBJECT_MAPPER.readTree(config);
            JsonNode externalParser = root.at(EXTERNAL_PARSER_POINTER);
            JsonNode captureMap = externalParser.at(CAPTURE_MAP_POINTER);
            if (!(externalParser instanceof ObjectNode) || !(captureMap instanceof ObjectNode))
            {
                throw new IOException("Unexpected structure of " + EXIFTOOL_CONFIG);
            }

            String[] command = exifRuntimeExec == null ? null : exifRuntimeExec.getCommand();
            if (command != null && command.length > 0)
            {
                logger.debug("Command to be executed determined from RuntimeExec");
                ArrayNode commandLine = ((ObjectNode) externalParser).putArray("commandLine");
                toTikaCommandLine(command).forEach(commandLine::add);
            }
            else
            {
                logger.debug("Command to be executed determined from {}", EXIFTOOL_CONFIG);
            }
            List<String> commandLine = new ArrayList<>();
            externalParser.get("commandLine").forEach(arg -> commandLine.add(arg.asText()));
            logger.debug("Command to be executed: {}", String.join(" ", commandLine));
            setSeparator(findSeparator(commandLine));

            for (String key : metadataKeys)
            {
                ((ObjectNode) captureMap).put(key, capturePattern(key));
            }
            customiser.accept((ObjectNode) externalParser);

            TikaJsonConfig tikaJsonConfig = TikaJsonConfig.load(new ByteArrayInputStream(OBJECT_MAPPER.writeValueAsBytes(root)));
            parser = TikaLoader.load(tikaJsonConfig, classLoader).loadParsers();

            // Tika disables an external parser whose check command fails, without logging it
            if (parser.getSupportedTypes(new ParseContext()).isEmpty())
            {
                logger.error("ExifTool is not available, ExifToolExtractions not enabled. Please check ExifTool is installed correctly.");
            }
        }
        catch (IOException | TikaException e)
        {
            logger.error("Error creating ExifToolParser from config, ExifToolExtractions not enabled: ", e);
            setSeparator(null);
        }
        this.exifTool = parser;
    }

    /**
     * Converts a command from the {@code transform.core.tika.exifTool.*} properties into the arguments of Tika's external-parser. The input file token is renamed, and an argument with {@code ${OUTPUT}}, such as {@code FOO=${OUTPUT}}, is dropped, as it only existed to make the old ExternalParser create an output file that was never used. A leading {@code env} is dropped too, unless it still sets a variable or has an option.
     */
    static List<String> toTikaCommandLine(String... command)
    {
        List<String> commandLine = new ArrayList<>();
        for (String arg : command)
        {
            if (!arg.contains(COMMAND_OUTPUT_TOKEN))
            {
                String tikaArg = arg.replace(COMMAND_INPUT_TOKEN, TIKA_INPUT_TOKEN);
                // No shell is involved, so surrounding quotes would be passed to ExifTool literally
                if (tikaArg.length() > 1 && tikaArg.startsWith("\"") && tikaArg.endsWith("\""))
                {
                    tikaArg = tikaArg.substring(1, tikaArg.length() - 1);
                }
                commandLine.add(tikaArg);
            }
        }
        if (commandLine.size() > 1 && "env".equals(commandLine.get(0))
                && !commandLine.get(1).contains("=") && !commandLine.get(1).startsWith("-"))
        {
            commandLine.remove(0);
        }
        return commandLine;
    }

    /**
     * @return the pattern that captures the value of {@code tag} from a line printed by {@code exiftool -args -G1}, such as {@code -XMP-dc:Creator=John Smith}.
     */
    static String capturePattern(String tag)
    {
        return "^-" + Pattern.quote(tag) + "=(.*)";
    }

    public void setSeparator(String sep)
    {
        this.separator = sep;
    }

    public String getSeparator()
    {
        return this.separator;
    }

    /**
     * @return the argument after {@code -sep} in the external-parser's command line, or ExifTool's default separator.
     */
    static String findSeparator(List<String> commandLine)
    {
        int setting = commandLine.indexOf(SEPARATOR_SETTING);
        return setting >= 0 && setting + 1 < commandLine.size() ? commandLine.get(setting + 1) : DEFAULT_SEPARATOR;
    }

    @Override
    public Set<MediaType> getSupportedTypes(ParseContext context)
    {
        return exifTool == null ? Collections.emptySet() : exifTool.getSupportedTypes(context);
    }

    @Override
    public void parse(TikaInputStream stream, ContentHandler handler, Metadata metadata, ParseContext context)
            throws IOException, SAXException, TikaException
    {
        MediaType mediaType = MediaType.parse(metadata.get(HttpHeaders.CONTENT_TYPE));

        if (getSupportedTypes(context).contains(mediaType))
        {
            exifTool.parse(stream, handler, metadata, context);
        }

        switch (mediaType.getType() + "/" + mediaType.getSubtype())
        {
        case MIMETYPE_IMAGE_JPEG:
            parseAdditional(new JpegParser(), stream, handler, metadata, context, mediaType);
            break;
        case MIMETYPE_IMAGE_TIFF:
            parseAdditional(new TiffParser(), stream, handler, metadata, context, mediaType);
            break;
        default:
            parseAdditional(new ImageParser(), stream, handler, metadata, context, mediaType);
        }
    }

    private void parseAdditional(Parser parser, TikaInputStream tis, ContentHandler handler, Metadata metadata, ParseContext context,
            MediaType mediaType) throws IOException, SAXException, TikaException
    {
        if (parser.getSupportedTypes(context).contains(mediaType))
        {
            parser.parse(tis, handler, metadata, context);
        }
    }
}
