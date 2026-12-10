using System.Text.Json;
using Microsoft.CodeAnalysis;
using Microsoft.CodeAnalysis.CSharp;
using Microsoft.CodeAnalysis.CSharp.Syntax;

namespace AvaloniaStudio.Previewer;

internal static class HandlerPlanner
{
    private static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web);
    private sealed record Request(string Source, string ClassName, string Method, string Parameters);
    private sealed record Plan(int Offset = 0, string Text = "", string? Error = null);

    public static async Task<int> RunAsync()
    {
        try
        {
            var request = JsonSerializer.Deserialize<Request>(await Console.In.ReadToEndAsync(), Json)
                ?? throw new InvalidDataException("No handler request was provided.");
            Console.WriteLine(JsonSerializer.Serialize(Build(request), Json));
            return 0;
        }
        catch (Exception e)
        {
            Console.WriteLine(JsonSerializer.Serialize(new Plan(Error: e.Message), Json));
            return 1;
        }
    }

    private static Plan Build(Request request)
    {
        if (!SyntaxFacts.IsValidIdentifier(request.Method) || SyntaxFacts.GetKeywordKind(request.Method) != SyntaxKind.None)
            return new Plan(Error: "Enter a valid C# method name.");
        var signature = SyntaxFactory.ParseMemberDeclaration(
            $"private void {request.Method}({request.Parameters}) {{ }}") as MethodDeclarationSyntax;
        if (signature is null || signature.ContainsDiagnostics)
            return new Plan(Error: "This event signature could not be generated.");
        var syntax = CSharpSyntaxTree.ParseText(request.Source);
        var type = syntax.GetRoot().DescendantNodes().OfType<ClassDeclarationSyntax>()
            .FirstOrDefault(candidate => FullName(candidate) == request.ClassName);
        if (type is null)
            return new Plan(Error: $"The chosen file does not declare {request.ClassName}.");
        if (type.OpenBraceToken.IsMissing || type.CloseBraceToken.IsMissing)
            return new Plan(Error: "Complete the code-behind class before adding a handler.");

        var named = type.Members.OfType<MethodDeclarationSyntax>()
            .Where(method => method.Identifier.ValueText == request.Method).ToArray();
        var existing = named.FirstOrDefault(method =>
            method.ReturnType.ToString() is "void" &&
            method.ParameterList.Parameters.All(parameter => parameter.Modifiers.Count == 0) &&
            method.ParameterList.Parameters.Select(parameter => ShortType(parameter.Type))
                .SequenceEqual(signature.ParameterList.Parameters.Select(parameter => ShortType(parameter.Type))));
        if (existing != null)
            return new Plan(existing.Identifier.SpanStart);
        if (named.Length != 0)
            return new Plan(Error: $"{request.Method} already exists with a different signature.");

        var close = type.CloseBraceToken.SpanStart;
        var line = syntax.GetText().Lines.GetLineFromPosition(close);
        var closingIndent = request.Source[line.Start..close];
        var newline = request.Source.Contains("\r\n", StringComparison.Ordinal) ? "\r\n" : "\n";
        var ownLine = closingIndent.All(character => character is ' ' or '\t');
        if (!ownLine)
            closingIndent = new string(request.Source[line.Start..close].TakeWhile(character => character is ' ' or '\t').ToArray());
        var memberIndent = closingIndent + (closingIndent.Contains('\t') ? "\t" : "    ");
        if (type.Members.FirstOrDefault() is { } first)
        {
            var memberLine = syntax.GetText().Lines.GetLineFromPosition(first.SpanStart).Start;
            var existingIndent = request.Source[memberLine..first.SpanStart];
            if (existingIndent.Length > closingIndent.Length && existingIndent.All(character => character is ' ' or '\t'))
                memberIndent = existingIndent;
        }
        var methodText = memberIndent + $"private void {request.Method}({request.Parameters})" + newline +
            memberIndent + "{" + newline + memberIndent + "}" + newline;
        return new Plan(ownLine ? line.Start : close,
            newline + methodText + (ownLine ? "" : closingIndent));
    }

    private static string FullName(ClassDeclarationSyntax type)
    {
        var scope = type.Ancestors().Reverse().Select(node => node switch
        {
            BaseNamespaceDeclarationSyntax ns => ns.Name.WithoutTrivia().ToString(),
            TypeDeclarationSyntax outer => outer.Identifier.ValueText,
            _ => "",
        }).Where(part => part.Length != 0);
        return string.Join(".", scope.Append(type.Identifier.ValueText));
    }

    private static string ShortType(TypeSyntax? type) => type switch
    {
        QualifiedNameSyntax name => ShortType(name.Right),
        AliasQualifiedNameSyntax name => ShortType(name.Name),
        NullableTypeSyntax nullable => ShortType(nullable.ElementType),
        _ => type?.WithoutTrivia().ToString() is { } name ? (name == "Object" ? "object" : name) : "",
    };
}
