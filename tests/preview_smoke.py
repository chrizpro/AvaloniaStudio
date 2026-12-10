import io
import argparse
import json
import socket
import struct
import subprocess
from pathlib import Path

from PIL import Image

parser = argparse.ArgumentParser(description="Check the AvaloniaStudio preview protocol and project styling.")
parser.add_argument("dll", type=Path, help="Path to the published AvaloniaStudio.Previewer.dll")
args = parser.parse_args()

fixture = Path("build/qa/ReleaseStyles").resolve()
fixture.mkdir(parents=True, exist_ok=True)
project = fixture / "Themed.csproj"
project.write_text('<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup><AssemblyName>StyledApp</AssemblyName></PropertyGroup></Project>')
(fixture / "App.axaml").write_text("""<Application xmlns="https://github.com/avaloniaui"
 xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml" x:Class="Test.App" RequestedThemeVariant="Dark">
 <Application.Resources><ResourceDictionary><ResourceDictionary.MergedDictionaries>
  <ResourceInclude Source="avares://StyledApp/Tokens.axaml"/>
 </ResourceDictionary.MergedDictionaries></ResourceDictionary></Application.Resources>
 <Application.Styles><FluentTheme/><StyleInclude Source="/Theme.axaml"/></Application.Styles>
</Application>""")
(fixture / "Tokens.axaml").write_text("""<ResourceDictionary xmlns="https://github.com/avaloniaui"
 xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml">
 <SolidColorBrush x:Key="PanelBrush" Color="#2475B8" />
</ResourceDictionary>""")
(fixture / "Theme.axaml").write_text("""<Styles xmlns="https://github.com/avaloniaui">
 <Style Selector="Border.example"><Setter Property="Background" Value="{DynamicResource PanelBrush}"/></Style>
</Styles>""")
markup = """<Window xmlns="https://github.com/avaloniaui" Width="55" Height="55" Design.Width="120" Design.Height="100">
 <Border Classes="example" Margin="15"/>
</Window>"""

def write(stream, value):
    data = json.dumps(value).encode()
    stream.write(struct.pack("<I", len(data)) + data)
    stream.flush()

def read(stream):
    size = struct.unpack("<I", stream.read(4))[0]
    header = json.loads(stream.read(size))
    return header, stream.read(header.get("payloadLength", 0))

def render(stream, seq, expected):
    write(stream, {"type":"render", "seq":seq, "xaml":markup, "width":500, "height":420, "scale":1,
                   "designTargets":True, "projectFile":str(project)})
    header, png = read(stream)
    assert header["type"] == "frame", header
    assert header["width"] == 120 and header["height"] == 100, header
    image = Image.open(io.BytesIO(png)).convert("RGB")
    assert image.getpixel((60,50)) == expected, image.getpixel((60,50))
    assert [target["kind"] for target in header["targets"]] == ["Window", "Border"]

host = subprocess.Popen(["dotnet", str(args.dll)],
                        stdout=subprocess.PIPE, text=True)
try:
    port = int(host.stdout.readline().split(":")[1])
    with socket.create_connection(("127.0.0.1", port), timeout=20) as sock, sock.makefile("rwb") as stream:
        ready, _ = read(stream)
        assert ready["type"] == "ready"
        assert {"Button", "StackPanel", "ItemsControl", "Polygon", "Viewbox", "TextBlock"} <= set(ready["controls"])
        assert {"Window", "TopLevel"}.isdisjoint(ready["controls"])
        render(stream, 1, (0x24,0x75,0xB8))
        tokens = fixture / "Tokens.axaml"
        tokens.write_text(tokens.read_text().replace("#2475B8", "#983878"))
        render(stream, 2, (0x98,0x38,0x78))
        write(stream, {"type":"render", "seq":3, "xaml":"<Window", "projectFile":str(project)})
        assert read(stream)[0]["type"] == "error"
        render(stream, 4, (0x98,0x38,0x78))
        tabs = """<Window xmlns="https://github.com/avaloniaui" Width="200" Height="140">
  <TabControl SelectedIndex="0">
    <TabItem Header="First"><TextBlock Name="FirstTab" Text="first"/></TabItem>
    <TabItem Header="Second"><TextBlock Name="SecondTab" Text="second"/></TabItem>
  </TabControl>
</Window>"""
        for seq, expected in [(5, "SecondTab"), (6, "FirstTab")]:
            request = {"type":"render", "seq":seq, "xaml":tabs, "designTargets":True}
            if seq == 5:
                request["previewTab"] = {"start":tabs.index("<TabControl"), "index":1}
            write(stream, request)
            header, _ = read(stream)
            assert header["type"] == "frame", header.get("message")
            visible = [target["instanceName"] for target in header["targets"]
                       if target["kind"] == "TextBlock" and target["width"] > 0]
            assert visible == [expected], visible
        write(stream, {"type":"render", "seq":7, "xaml":Path("samples/LayoutWorkflow.axaml").read_text(),
                       "width":900, "height":580, "designTargets":True})
        header, _ = read(stream)
        assert header["type"] == "frame", header.get("message")
        cards = {"BlueCard", "GreenCard", "AmberCard"}
        assert {target["instanceName"] for target in header["targets"]
                if target["instanceName"] in cards and target["width"] > 0} == cards
        surface = """<Canvas xmlns="https://github.com/avaloniaui">
  <Border Canvas.Left="10" Canvas.Top="12" Width="40" Height="30" Background="Blue" />
</Canvas>"""
        request = {"type":"render", "xaml":surface, "designTargets":True, "lazyTimelineProperties":True}
        previous = None
        for seq, width, scale in [(8, 200, 1), (9, 240, 1), (10, 240, 1.25), (11, 240, 1.25), (12, 240, 1.25)]:
            write(stream, dict(request, seq=seq, width=width, height=160, scale=scale, forceReload=seq == 12))
            header, png = read(stream)
            assert header["type"] == "frame", header.get("message")
            image = Image.open(io.BytesIO(png)).convert("RGB")
            assert image.size == (int(width * scale), int(160 * scale)), image.size
            assert image.getpixel((int(20 * scale), int(22 * scale))) == (0, 0, 255)
            assert all(not target["timelineProperties"] for target in header["targets"])
            border = next(target for target in header["targets"] if target["kind"] == "Border")
            if previous is not None:
                write(stream, {"type":"inspectTimeline", "frame":previous, "start":border["start"]})
                assert read(stream)[0]["properties"] == []
            write(stream, {"type":"inspectTimeline", "frame":seq, "start":border["start"]})
            inspection, _ = read(stream)
            assert inspection["type"] == "timelineProperties" and inspection["frame"] == seq
            assert any(prop["attribute"] == "Width" for prop in inspection["properties"]), inspection
            previous = seq
        sample = {"start":border["start"], "values":{"Canvas.Left":"70"}}
        for seq, timeline_sample, expected_left in [(13, sample, 70), (14, None, 10)]:
            render_request = dict(request, seq=seq, width=240, height=160)
            if timeline_sample is not None:
                render_request["timelineSample"] = timeline_sample
            write(stream, render_request)
            header, png = read(stream)
            assert header["type"] == "frame", header.get("message")
            image = Image.open(io.BytesIO(png)).convert("RGB")
            assert image.getpixel((expected_left + 10, 22)) == (0, 0, 255)
        layout = """<Grid xmlns="https://github.com/avaloniaui" ColumnDefinitions="*,*,*">
          <Border/><StackPanel Grid.Column="1" Spacing="9"><TextBox/></StackPanel>
          <WrapPanel Grid.Column="2" Orientation="Vertical" ItemSpacing="6" LineSpacing="11">
            <DockPanel LastChildFill="False"><Button DockPanel.Dock="Right" Content="Docked"/></DockPanel>
          </WrapPanel></Grid>"""
        write(stream, {"type":"render", "seq":20, "xaml":layout, "width":600, "height":240,
                       "designTargets":True, "lazyTimelineProperties":True})
        header, _ = read(stream)
        assert header["type"] == "frame", header.get("message")
        by_kind = {target["kind"]: target for target in header["targets"]}
        assert [by_kind[k]["position"]["column"] for k in ("Border","StackPanel","WrapPanel")] == [0,1,2]
        wrap = by_kind["WrapPanel"]["layoutValues"]
        assert (wrap["Orientation"],wrap["ItemSpacing"],wrap["LineSpacing"]) == ("Vertical","6","11")
        assert by_kind["StackPanel"]["layoutValues"]["Spacing"] == "9"
        assert by_kind["DockPanel"]["layoutValues"]["LastChildFill"] == "False"
        assert by_kind["Button"]["moveLayout"] is not None
        catalog = Path("samples/DesignData.axaml").read_text()
        sample_source = Path("samples")
        compiled_fixture = Path("build/qa/CompiledPreview").resolve()
        compiled_fixture.mkdir(parents=True, exist_ok=True)
        sample_project = compiled_fixture / "AvaloniaStudio.Sample.csproj"
        sample_project.write_text((sample_source / sample_project.name).read_text()
                                  .replace("<OutputType>WinExe</OutputType>", "<OutputType>Library</OutputType>"))
        for name in ("DesignData.axaml", "DesignData.axaml.cs", "StylingWorkflow.axaml.cs", "SharedButtonStyles.axaml"):
            (compiled_fixture / name).write_bytes((sample_source / name).read_bytes())
        subprocess.run(["dotnet", "build", str(sample_project), "--nologo"], check=True)
        write(stream, {"type":"render", "seq":21, "xaml":catalog, "width":420, "height":320,
                       "projectFile":str(sample_project), "designTargets":True})
        header, _ = read(stream)
        assert header["type"] == "frame", header.get("message")
        hits = header["templateHits"]
        assert len(hits) == 3 and len({hit["y"] for hit in hits}) == 3, hits
        assert all(hit["start"] == catalog.index("<DataTemplate ") for hit in hits)
        assert "Border" not in [target["kind"] for target in header["targets"]]
        resources = """<ResourceDictionary xmlns="https://github.com/avaloniaui"
          xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml">
          <SolidColorBrush x:Key="Example">Red</SolidColorBrush>
          <Design.PreviewWith><Border Background="{DynamicResource Example}"/></Design.PreviewWith>
        </ResourceDictionary>"""
        write(stream, {"type":"render", "seq":22, "xaml":resources, "width":80, "height":80})
        header, png = read(stream)
        assert header["type"] == "frame", header.get("message")
        assert Image.open(io.BytesIO(png)).convert("RGB").getpixel((40,40)) == (255,0,0)
        styling = Path("samples/StylingWorkflow.axaml").read_text()
        button_start = styling.index("<Button ")
        for seq, theme, expected in [(23, "Light", (214,232,252)), (24, "Dark", (39,63,111)),
                                      (25, "HighContrast", (255,255,66))]:
            write(stream, {"type":"render", "seq":seq, "xaml":styling, "width":420, "height":320,
                           "projectFile":str(sample_project), "designTargets":True,
                           "theme":theme, "state":{"start":button_start, "className":".primary"}})
            header, png = read(stream)
            assert header["type"] == "frame", header.get("message")
            image = Image.open(io.BytesIO(png)).convert("RGB")
            assert expected in set(image.getdata()), (theme, expected)
            write(stream, {"type":"inspectTimeline", "frame":seq, "start":button_start})
            inspection = read(stream)[0]["inspection"]
            assert "{CompiledBinding Products}" in inspection["bindings"], inspection["bindings"]
            assert "{Binding Text, ElementName=NameBox}" in inspection["bindings"]
            brush = inspection["values"]["BorderBrush"]
            assert "Button.primary" in brush and ("#ff6495ed" in brush.lower() or "cornflowerblue" in brush.lower()), brush
        animation = """<Canvas xmlns="https://github.com/avaloniaui">
          <Border Canvas.Left="10" Canvas.Top="10" Width="20" Height="20" Background="Blue" Name="Card">
            <Border.Styles><Style Selector="Border#Card"><!-- AvaloniaStudio timeline -->
              <Style.Animations><Animation Duration="0:0:1" FillMode="Forward">
                <KeyFrame KeyTime="0:0:0"><Setter Property="TranslateTransform.X" Value="0"/></KeyFrame>
                <KeyFrame KeyTime="0:0:1" KeySpline="0.42,0,0.58,1">
                  <Setter Property="TranslateTransform.X" Value="80"/>
                </KeyFrame>
              </Animation></Style.Animations>
            </Style></Border.Styles>
          </Border>
        </Canvas>"""
        start = animation.index("<Border ")
        request = {"type":"render", "seq":26, "xaml":animation, "width":160, "height":100,
                   "designTargets":True, "timelineSample":{"start":start, "values":{"TranslateTransform.X":"40"}}}
        write(stream, request)
        header, png = read(stream)
        assert header["type"] == "frame", header.get("message")
        track = header["targets"][1]["timeline"]["tracks"][0]
        assert track["property"] == "TranslateTransform.X"
        assert track["keys"][1]["time"] == 1000 and track["keys"][1]["curve"] == [0.42, 0, 0.58, 1]
        assert Image.open(io.BytesIO(png)).convert("RGB").getpixel((60, 20)) == (0,0,255)
        from time import sleep
        runtime = dict(request, seq=27, xaml=animation.replace("<!-- AvaloniaStudio timeline -->", ""))
        del runtime["timelineSample"]
        write(stream, runtime)
        header, _ = read(stream)
        assert header["type"] == "frame", header.get("message")
        sleep(1.4)
        write(stream, dict(runtime, seq=28, width=161))
        header, png = read(stream)
        assert header["type"] == "frame", header.get("message")
        assert Image.open(io.BytesIO(png)).convert("RGB").getpixel((100, 20)) == (0,0,255)
        custom = """<Border xmlns="https://github.com/avaloniaui" xmlns:custom="using:AvaloniaStudio.Sample">
          <custom:DesignData />
        </Border>"""
        write(stream, {"type":"render", "seq":29, "xaml":custom, "width":400, "height":180,
                       "projectFile":str(sample_project), "designTargets":True})
        header, png = read(stream)
        assert header["type"] == "frame", header.get("message")
        assert [target["kind"] for target in header["targets"]] == ["Border", "DesignData"]
        # The reused view supplies its own dark text inside the light preview.
        assert any(max(pixel) < 128 for pixel in Image.open(io.BytesIO(png)).convert("RGB").getdata())
        (fixture / "View Styles.axaml").write_text('<Styles xmlns="https://github.com/avaloniaui">'
            '<Style Selector="Button.priority"><Setter Property="BorderBrush" Value="Red"/></Style>'
            '<Style Selector="Button.priority"><Setter Property="BorderBrush" Value="Blue"/></Style></Styles>')
        view = """<UserControl xmlns="https://github.com/avaloniaui"><UserControl.Styles>
          <StyleInclude Source="/View%20Styles.axaml"/>
        </UserControl.Styles><Button Classes="priority" Content="Test"/></UserControl>"""
        for seq, local in [(30, ""), (31, ' BorderBrush="Green"')]:
            source = view.replace('Content="Test"', 'Content="Test"' + local)
            write(stream, {"type":"render", "seq":seq, "xaml":source, "projectFile":str(project),
                           "viewFile":str(fixture / "TestView.axaml"), "designTargets":True})
            header, _ = read(stream)
            assert header["type"] == "frame", header.get("message")
            start = next(t["start"] for t in header["targets"] if t["kind"] == "Button")
            assert source[start:].startswith("<Button ")
            write(stream, {"type":"inspectTimeline", "frame":seq, "start":start})
            inspection = read(stream)[0]["inspection"]
            brush = inspection["candidates"]["BorderBrush"]
            assert len([row for row in brush if row["source"] == "Style Button.priority"]) == 2, brush
            winners = [row for row in brush if row["wins"]]
            assert len(winners) == 1, brush
            if local:
                assert winners[0]["source"] == "Local", brush
            else:
                assert winners[0]["value"].lower() in ("blue", "#ff0000ff"), brush
                assert winners[0]["source"] == "Style Button.priority", brush
            properties = {p["name"]: p for p in inspection["properties"]}
            assert properties["MinHeight"]["editor"] == "Number"
            assert properties["VerticalContentAlignment"]["editor"] == "Enum"
            assert properties["Bounds"]["editor"] is None
        layout_preview = """<Grid xmlns="https://github.com/avaloniaui" RowDefinitions="*,*" ColumnDefinitions="*,*">
          <Border Padding="2"><TextBlock Text="Layout preview"/></Border>
        </Grid>"""
        start = layout_preview.index("<Border ")
        for seq, preview in [(32, True), (33, False)]:
            request = {"type":"render", "seq":seq, "xaml":layout_preview, "width":200, "height":160,
                       "designTargets":True}
            if preview:
                request["timelineSample"] = {"start":start, "values":{"Padding":"12,14,16,18",
                                              "Grid.RowSpan":"2", "Grid.ColumnSpan":"2"}}
            write(stream, request)
            header, _ = read(stream)
            assert header["type"] == "frame", header.get("message")
            border = next(t for t in header["targets"] if t["kind"] == "Border")
            text = next(t for t in header["targets"] if t["kind"] == "TextBlock")
            assert border["start"] == start
            assert (border["position"]["rowSpan"], border["position"]["columnSpan"]) == ((2, 2) if preview else (1, 1))
            assert (text["x"], text["y"]) == ((12, 14) if preview else (2, 2))
        for seq, name_attribute, text in [(34, "Name", "Hello"), (35, "x:Name", "Updated text")]:
            binding = ('<StackPanel xmlns="https://github.com/avaloniaui" xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml">'
                       f'<TextBox {name_attribute}="NameInput" Text="{text}"/>'
                       '<Label Content="{Binding Text, ElementName=NameInput}"/></StackPanel>')
            write(stream, {"type":"render", "seq":seq, "xaml":binding, "width":200, "height":160,
                           "designTargets":True, "lazyTimelineProperties":True})
            header, _ = read(stream)
            assert header["type"] == "frame", header.get("message")
            assert next(t for t in header["targets"] if t["kind"] == "TextBox")["instanceName"] == "NameInput"
            label = next(t for t in header["targets"] if t["kind"] == "Label")
            write(stream, {"type":"inspectTimeline", "frame":seq, "start":label["start"]})
            inspection = read(stream)[0]["inspection"]
            assert "{Binding Text, ElementName=NameInput}" in inspection["bindings"]
            assert inspection["values"]["Content"].endswith(text)
        for seq, context in [(36, "StackPanel.DataContext"), (37, "Design.DataContext")]:
            data_view = ('<StackPanel xmlns="https://github.com/avaloniaui" xmlns:vm="using:AvaloniaStudio.Sample">'
                         f'<{context}><vm:DesignCatalog /></{context}>'
                         '<Label Content="{ReflectionBinding Products[0], Mode=OneWay}" /></StackPanel>')
            write(stream, {"type":"render", "seq":seq, "xaml":data_view, "width":200, "height":160,
                           "projectFile":str(sample_project), "designTargets":True, "lazyTimelineProperties":True})
            header, _ = read(stream)
            assert header["type"] == "frame", header.get("message")
            label = next(t for t in header["targets"] if t["kind"] == "Label")
            write(stream, {"type":"inspectTimeline", "frame":seq, "start":label["start"]})
            inspection = read(stream)[0]["inspection"]
            assert "{ReflectionBinding Products}" in inspection["bindings"], inspection["bindings"]
            assert inspection["values"]["Content"].endswith("Desk lamp"), inspection["values"]["Content"]
        write(stream, {"type":"shutdown"})
    assert host.wait(timeout=20) == 0
finally:
    if host.poll() is None:
        host.terminate()
print("Project styles, preview-only tabs, render recovery, cached resize and scale, refresh, and Timeline checks passed")
